/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/camera/plane.hpp>

#include <algorithm>
#include <cmath>
#include <limits>

namespace mir {
namespace {

using Tile = std::int64_t;
constexpr Tile minimum = std::numeric_limits<Tile>::min();
constexpr Tile maximum = std::numeric_limits<Tile>::max();

bool valid(PlaneAxis axis) noexcept {
    return axis.fraction >= 0 && axis.fraction < 1;
}

bool validScale(double scale) noexcept {
    return scale > 0 && std::isfinite(scale);
}

std::optional<double> localPixels(PlaneAxis point, PlaneAxis origin, double scale) noexcept {
    if (!valid(point) || !valid(origin)) return {};

    const auto tiles = tileDifference(point.tile, origin.tile);
    if (!tiles) return {};
    const double whole = static_cast<double>(*tiles);
    if (whole >= 0x1p63 || static_cast<Tile>(whole) != *tiles) return {};

    // Measure both sides of a shared edge before adding the small distances.
    double offset;
    if (*tiles == 1) {
        offset = (1 - origin.fraction) + point.fraction;
    } else if (*tiles == -1) {
        offset = -((1 - point.fraction) + origin.fraction);
    } else {
        const double fraction = point.fraction - origin.fraction;
        offset = whole + fraction;
        if (fraction != 0 && offset == whole) return {};
    }
    const double pixels = offset * scale;
    if (!std::isfinite(pixels) || (pixels == 0 && offset != 0)) return {};
    return pixels;
}

std::optional<PlaneAxis> translate(PlaneAxis origin, double pixels, double scale) noexcept {
    if (!valid(origin)) return {};
    const double offset = pixels / scale;
    if (!(offset >= -0x1p63 && offset < 0x1p63) || (offset == 0 && pixels != 0)) return {};

    double whole;
    const double part = std::modf(offset, &whole);
    const auto delta = static_cast<Tile>(whole);
    if ((delta > 0 && origin.tile > maximum - delta) ||
        (delta < 0 && origin.tile < minimum - delta)) return {};
    Tile tile = origin.tile + delta;

    double fraction = origin.fraction + part;
    if (fraction < 0) {
        if (tile == minimum) return {};
        --tile;
        fraction = part <= -0.5 ? (1 + part) + origin.fraction : 1 + fraction;
        // A sub-ulp borrow can round back to the original tile boundary.
        if (fraction == 1) return PlaneAxis{tile + 1, 0};
    } else if (fraction >= 1) {
        if (tile == maximum) return {};
        ++tile;
        // Subtract one from the larger term exactly, preserving subpixel carry.
        const auto [small, large] = std::minmax(origin.fraction, part);
        fraction = std::max(0.0, small - (1 - large));
    }
    const PlaneAxis result{tile, fraction};
    if (!valid(result)) return {};
    return result;
}

} // namespace

std::optional<Tile> lastTileIndex(int level) noexcept {
    if (level < 0 || level > 63) return {};
    return maximum >> (63 - level);
}

std::optional<Tile> tileDifference(Tile tile, Tile origin) noexcept {
    if ((origin > 0 && tile < minimum + origin) ||
        (origin < 0 && tile > maximum + origin)) return {};
    return tile - origin;
}

std::optional<LocalPoint> PlaneTransform::project(PlanePoint point) const noexcept {
    if (!validScale(pixelsPerTile)) return {};
    const auto x = localPixels(point.x, origin.x, pixelsPerTile);
    const auto y = localPixels(point.y, origin.y, pixelsPerTile);
    if (!x || !y) return {};
    return LocalPoint{*x, *y};
}

std::optional<PlanePoint> PlaneTransform::unproject(LocalPoint pixels) const noexcept {
    if (!validScale(pixelsPerTile)) return {};
    const auto x = translate(origin.x, pixels.x, pixelsPerTile);
    const auto y = translate(origin.y, pixels.y, pixelsPerTile);
    if (!x || !y) return {};
    return PlanePoint{*x, *y};
}

std::optional<GpuPoint> PlaneTransform::projectToGpu(PlanePoint point) const noexcept {
    const auto pixels = project(point);
    constexpr double limit = std::numeric_limits<float>::max();
    if (!pixels || std::abs(pixels->x) > limit || std::abs(pixels->y) > limit) return {};
    return GpuPoint{static_cast<float>(pixels->x), static_cast<float>(pixels->y)};
}

} // namespace mir
