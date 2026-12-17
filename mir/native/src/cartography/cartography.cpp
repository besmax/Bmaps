/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/cartography/cartography.hpp>

#include <cmath>
#include <numbers>

namespace mir {
namespace {

using Index = std::int64_t;
constexpr double pi = std::numbers::pi;
// atan(sinh(pi)) in degrees, split at the nearest binary64 value.
constexpr double cutoff = 85.05112877980659;
constexpr double cutoffTail = 3.013853512169533e-15;

bool valid(PlaneAxis axis) noexcept {
    return axis.fraction >= 0 && axis.fraction < 1;
}

bool within(PlaneAxis axis, PlaneAxis end, bool closed) noexcept {
    return valid(axis) && axis.tile >= 0 &&
           (axis.tile < end.tile || (axis.tile == end.tile &&
            (axis.fraction < end.fraction || (closed && axis.fraction == end.fraction))));
}

PlaneAxis extent(Index pixels, int size) noexcept {
    return {pixels / size, static_cast<double>(pixels % size) / size};
}

// Add the small offset before converting back to a normalized split axis.
PlaneAxis offsetFrom(Index anchor, double offset) noexcept {
    double whole;
    double fraction = std::modf(offset, &whole);
    Index tile = anchor + static_cast<Index>(whole);
    if (fraction < 0) {
        fraction += 1;
        --tile;
        if (fraction == 1) fraction = std::nextafter(1., 0.);
    }
    return {tile, fraction};
}

double distanceFrom(PlaneAxis axis, Index anchor) noexcept {
    return static_cast<double>(axis.tile - anchor) + axis.fraction;
}

PlaneAxis imageAxis(double pixels, int size) noexcept {
    const auto whole = static_cast<Index>(pixels);
    const double residual = static_cast<double>(whole % size) + (pixels - static_cast<double>(whole));
    return offsetFrom(whole / size, residual / size);
}

PlaneAxis longitudeAxis(double lon, Index side) noexcept {
    const bool nearEdge = std::abs(lon) > 90;
    const Index anchor = nearEdge ? (lon > 0 ? side : 0) : side / 2;
    const double degrees = nearEdge ? lon - std::copysign(180., lon) : lon;
    const double scaled = degrees * side;
    const double whole = std::trunc(scaled / 360);
    // Recover the division remainder before the large tile index absorbs it.
    const double residual = std::fma(-whole, 360., scaled) / 360;
    const double midpointFraction = (!nearEdge && side == 1) ? 0.5 : 0;
    return offsetFrom(anchor + static_cast<Index>(whole), residual + midpointFraction);
}

PlaneAxis latitudeAxis(double lat, Index side) noexcept {
    const double absolute = std::abs(lat);
    if (absolute > cutoff) return {lat > 0 ? 0 : side, 0};
    if (absolute > 60) {
        // Evaluate the change in log(tan(colatitude/2)) from the poleward
        // edge via the tangent addition identity, avoiding cancellation.
        const double step = std::tan(((cutoff - absolute) + cutoffTail) * (pi / 360));
        const double edgeTangent = std::exp(-pi);
        const double distance = (std::log1p(step / edgeTangent) -
                                 std::log1p(-step * edgeTangent)) * (side / (2*pi));
        return offsetFrom(lat > 0 ? 0 : side, lat > 0 ? distance : -distance);
    }
    const double offset = -std::asinh(std::tan(lat * (pi / 180))) * (side / (2*pi));
    if (side == 1) return offsetFrom(0, 0.5 + offset);
    return offsetFrom(side / 2, offset);
}

double centered(PlaneAxis axis, Index side) noexcept {
    if (side == 1) return distanceFrom(axis, 0) - 0.5;
    return distanceFrom(axis, side / 2) / side;
}

double latitudeAt(PlaneAxis axis, Index side) noexcept {
    const double centeredY = centered(axis, side);
    if (std::abs(centeredY) < 0.25)
        return std::atan(std::sinh(-2*pi * centeredY)) * (180/pi);
    const double edgeDistance = std::abs(distanceFrom(axis, centeredY < 0 ? 0 : side)) / side;
    const double tangent = std::exp(-pi);
    const double change = std::expm1(2*pi * edgeDistance);
    const double angle = std::atan(tangent * change / (1 + tangent*tangent*(1 + change)));
    return std::copysign(cutoff - (angle * (360/pi) - cutoffTail), -centeredY);
}

Index normalize(Index x, Index side) noexcept {
    const Index remainder = x % side;
    return remainder < 0 ? remainder + side : remainder;
}
}

TileMatrix::TileMatrix(Index side, bool wrap, PlanePoint end, TileDimensions size) noexcept
    : side_(side), wrap_(wrap), end_(end), size_(size) {}

std::optional<TileMatrix> TileMatrix::localImage(Index width, Index height, int tileWidth,
                                                  int tileHeight) noexcept {
    if (width <= 0 || height <= 0 || tileWidth <= 0 || tileHeight <= 0) return {};
    return TileMatrix{0, false, {extent(width, tileWidth), extent(height, tileHeight)},
                      {tileWidth, tileHeight}};
}

std::optional<TileMatrix> TileMatrix::webMercator(int level, int tileWidth, int tileHeight,
                                                   bool wrapX) noexcept {
    if (level < 0 || level > 52 || tileWidth <= 0 || tileHeight <= 0) return {};
    const Index side = Index{1} << level;
    return TileMatrix{side, wrapX, {{side, 0}, {side, 0}}, {tileWidth, tileHeight}};
}

TileBounds TileMatrix::bounds() const noexcept {
    return {0, 0, end_.x.tile - (end_.x.fraction == 0), end_.y.tile - (end_.y.fraction == 0)};
}

std::optional<TileAddress> TileMatrix::coveredAddress(Index x, Index y, TileBounds coverage) const noexcept {
    const auto b = bounds();
    if (coverage.minX < 0 || coverage.minY < 0 || coverage.maxX > b.maxX || coverage.maxY > b.maxY)
        return {};
    if (wrap_) x = normalize(x, side_);
    if (x < coverage.minX || x > coverage.maxX || y < coverage.minY || y > coverage.maxY) return {};
    return TileAddress{x, y};
}

std::optional<TileAddress> TileMatrix::address(Index x, Index y) const noexcept {
    return coveredAddress(x, y, bounds());
}

std::optional<TileDimensions> TileMatrix::dimensions(Index x, Index y) const noexcept {
    const auto a = address(x, y);
    if (!a) return {};
    auto size = size_;
    if (a->x == end_.x.tile) size.width = static_cast<int>(std::round(end_.x.fraction * size.width));
    if (a->y == end_.y.tile) size.height = static_cast<int>(std::round(end_.y.fraction * size.height));
    return size;
}

std::optional<TileAddress> TileMatrix::query(PlanePoint p) const noexcept {
    if (wrap_) p.x.tile = normalize(p.x.tile, side_);
    if (!within(p.x, end_.x, false) || !within(p.y, end_.y, false)) return {};
    return TileAddress{p.x.tile, p.y.tile};
}

std::optional<TileAddress> TileMatrix::tileAt(LocalPoint lonLat) const noexcept {
    if (!side_ || std::abs(lonLat.y) > 85.0511287798066) return {};
    const auto p = forward(lonLat);
    if (!p) return {};
    const Index x = p->x.tile == side_ && !wrap_ ? side_ - 1 : p->x.tile;
    const Index y = p->y.tile == side_ ? side_ - 1 : p->y.tile;
    return address(x, y);
}

std::optional<PlanePoint> TileMatrix::forward(LocalPoint v) const noexcept {
    if (!std::isfinite(v.x) || !std::isfinite(v.y)) return {};
    if (side_) {
        if (std::abs(v.y) > 90 || (!wrap_ && std::abs(v.x) > 180)) return {};
        double lon = wrap_ ? std::remainder(v.x, 360.) : v.x;
        if (wrap_ && lon == 180) lon = -180;
        return PlanePoint{longitudeAxis(lon, side_), latitudeAxis(v.y, side_)};
    }
    if (v.x < 0 || v.y < 0 || v.x >= 0x1p63 || v.y >= 0x1p63) return {};
    const PlanePoint p{imageAxis(v.x, size_.width), imageAxis(v.y, size_.height)};
    if (!within(p.x, end_.x, true) || !within(p.y, end_.y, true)) return {};
    return p;
}

std::optional<LocalPoint> TileMatrix::inverse(PlanePoint p) const noexcept {
    if (wrap_) p.x.tile = normalize(p.x.tile, side_);
    if (!within(p.x, end_.x, true) || !within(p.y, end_.y, true)) return {};
    if (side_) {
        return LocalPoint{centered(p.x, side_) * 360, latitudeAt(p.y, side_)};
    }
    return LocalPoint{static_cast<double>(p.x.tile * size_.width) + p.x.fraction * size_.width,
                      static_cast<double>(p.y.tile * size_.height) + p.y.fraction * size_.height};
}

} // namespace mir
