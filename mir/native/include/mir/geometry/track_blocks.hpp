/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/core/mir.h>
#include <mir/camera/plane.hpp>

#include <algorithm>
#include <array>
#include <bitset>
#include <cmath>
#include <cstddef>
#include <limits>
#include <memory>
#include <optional>
#include <utility>
#include <vector>

namespace mir {

struct TrackBlock {
    static constexpr std::size_t capacity = 512;
    std::vector<PlanePoint> points;
    std::bitset<capacity> starts;
    // The incoming edge belongs to this block, including its contribution to the bounds.
    std::optional<PlanePoint> incoming;
    PlanePoint low, high;
};

/// Immutable, shareable track prefix. Blocks retain split plane coordinates, segment starts
/// and bounds for culling without reading individual points.
class TrackSnapshot {
public:
    using Block = std::shared_ptr<const TrackBlock>;

    TrackSnapshot() = default;

    [[nodiscard]] std::size_t blockCount() const { return sealed_->size() + (tail_ ? 1 : 0); }
    [[nodiscard]] std::size_t pointCount() const {
        return sealed_->size() * TrackBlock::capacity + (tail_ ? tail_->points.size() : 0);
    }
    [[nodiscard]] std::size_t segmentCount() const { return segments_; }
    [[nodiscard]] Block block(std::size_t index) const {
        if (index < sealed_->size()) return (*sealed_)[index];
        return index == sealed_->size() ? tail_ : nullptr;
    }

private:
    friend class TrackBlocks;
    using Directory = std::vector<Block>;
    TrackSnapshot(std::shared_ptr<const Directory> sealed, Block tail, std::size_t segments)
        : sealed_(std::move(sealed)), tail_(std::move(tail)), segments_(segments) {}

    std::shared_ptr<const Directory> sealed_ = std::make_shared<Directory>();
    Block tail_;
    std::size_t segments_{};
};

/// One writer. A snapshot can outlive the writer and be consumed on another thread.
class TrackBlocks {
public:
    static constexpr auto capacity = TrackBlock::capacity;

    [[nodiscard]] bool append(PlanePoint point, bool startsSegment = false) {
        if (!valid(point.x) || !valid(point.y)) return false;
        if (open_.points.empty()) {
            open_.points.reserve(capacity);
            if (sealed_->empty()) startsSegment = true;
            if (!startsSegment) open_.incoming = sealed_->back()->points.back();
            open_.low = open_.high = open_.incoming.value_or(point);
        }
        published_.reset();
        open_.starts[open_.points.size()] = startsSegment;
        open_.points.push_back(point);
        extend(point.x, open_.low.x, open_.high.x);
        extend(point.y, open_.low.y, open_.high.y);
        if (startsSegment) ++segments_;
        if (open_.points.size() == capacity) {
            sealed_ = std::make_shared<Directory>(*sealed_);
            sealed_->push_back(std::make_shared<const TrackBlock>(std::move(open_)));
            open_ = {};
        }
        return true;
    }

    [[nodiscard]] TrackSnapshot snapshot() const {
        if (!published_ && !open_.points.empty()) published_ = std::make_shared<const TrackBlock>(open_);
        return {sealed_, published_, segments_};
    }

private:
    static bool valid(PlaneAxis axis) { return axis.fraction >= 0 && axis.fraction < 1; }

    static void extend(PlaneAxis value, PlaneAxis& low, PlaneAxis& high) {
        auto less = [](PlaneAxis a, PlaneAxis b) {
            return a.tile < b.tile || (a.tile == b.tile && a.fraction < b.fraction);
        };
        if (less(value, low)) low = value;
        if (less(high, value)) high = value;
    }

    using Directory = TrackSnapshot::Directory;
    std::shared_ptr<Directory> sealed_ = std::make_shared<Directory>();
    TrackBlock open_;
    mutable TrackSnapshot::Block published_;
    std::size_t segments_{};
};

struct TrackStrokeStats {
    std::size_t blocksCulled{}, pointsVisited{}, triangles{};
};

namespace track_detail {

inline PlaneAxis split(double value) {
    const auto tile = static_cast<std::int64_t>(std::floor(value));
    const double part = value - tile;
    return part >= 1 ? PlaneAxis{tile + 1, 0} : PlaneAxis{tile, part};
}

// Projection can reject an inexact delta even when a zoomed-out viewport contains it.
// Cull only if the separation itself proves the bound is beyond the padded viewport.
inline bool separated(PlaneAxis upper, PlaneAxis lower, double scale, double extent) {
    if (upper.tile < lower.tile) return false;
    const auto tiles = std::uint64_t(upper.tile) - std::uint64_t(lower.tile);
    if (tiles == 0) return (upper.fraction - lower.fraction) * scale > extent;
    if (tiles == 1) return ((1 - lower.fraction) + upper.fraction) * scale > extent;
    const double wholeLowerBound = std::nextafter(static_cast<double>(tiles), 0.);
    const double distance = wholeLowerBound + (upper.fraction - lower.fraction);
    return std::nextafter(distance, 0.) * scale > extent;
}

inline LocalPoint add(LocalPoint a, LocalPoint b) { return {a.x + b.x, a.y + b.y}; }
inline LocalPoint subtract(LocalPoint a, LocalPoint b) { return {a.x - b.x, a.y - b.y}; }
inline LocalPoint scale(LocalPoint a, double s) { return {a.x * s, a.y * s}; }
inline double cross(LocalPoint a, LocalPoint b) { return a.x * b.y - a.y * b.x; }

// Intersecting a convex quad with the viewport adds at most one vertex per side.
using Polygon = std::array<LocalPoint, 8>;

inline std::size_t clip(const Polygon& input, std::size_t count, Polygon& output,
                        double LocalPoint::*axis, double edge, bool lower) {
    if (!count) return 0;
    auto inside = [&](LocalPoint p) { return lower ? p.*axis >= edge : p.*axis <= edge; };
    auto a = input[count - 1];
    std::size_t size = 0;
    for (std::size_t i = 0; i < count; ++i) {
        const auto b = input[i];
        if (inside(a) != inside(b)) {
            const double t = (edge - a.*axis) / (b.*axis - a.*axis);
            LocalPoint intersection{std::lerp(a.x, b.x, t), std::lerp(a.y, b.y, t)};
            intersection.*axis = edge;
            output[size++] = intersection;
        }
        if (inside(b)) output[size++] = b;
        a = b;
    }
    return size;
}

struct Edge {
    LocalPoint minus, plus;
};

struct Strip {
    Edge start, end;
    LocalPoint normal;
    double length;
};

template<class Emit>
class Stroke {
public:
    Stroke(LocalPoint viewport, double radius, Emit& emit)
        : viewport_(viewport), radius_(radius), emit_(emit) {}

    TrackStrokeStats stats;

    void finish() {
        if (pending_) draw(*pending_);
        pending_.reset();
        last_.reset();
    }

    bool push(LocalPoint p) {
        if (!last_) {
            last_ = p;
            return true;
        }
        if (*last_ == p) return true;
        const auto delta = subtract(p, *last_);
        const double length = std::hypot(delta.x, delta.y);
        if (!(length > 0) || !std::isfinite(length)) return false;
        const LocalPoint normal{-delta.y / length, delta.x / length};
        const auto offset = scale(normal, radius_);
        const auto edge = [&](LocalPoint v) { return Edge{subtract(v, offset), add(v, offset)}; };
        Strip next{edge(*last_), edge(p), normal, length};
        if (pending_) join(*pending_, next, *last_);
        pending_ = next;
        last_ = p;
        return true;
    }

private:
    void join(Strip& a, Strip& b, LocalPoint center) {
        const double turn = cross(a.normal, b.normal);
        if (turn == 0) {
            draw(a);
            return;
        }
        const bool right = turn > 0;
        const auto outerA = right ? a.end.minus : a.end.plus;
        const auto outerB = right ? b.start.minus : b.start.plus;
        const double dot = a.normal.x * b.normal.x + a.normal.y * b.normal.y;
        const double tangent = dot >= 0 ? turn / (1 + dot) : (1 - dot) / turn;
        const double inset = radius_ * std::abs(tangent);
        LocalPoint inner = center;
        // Trim both strips to one shared inner corner. For short edges or hairpins
        // keep the bevel bounded instead of extending the intersection past an endpoint.
        if (inset <= .5 * std::min(a.length, b.length)) {
            const auto corner = right ? a.end.plus : a.end.minus;
            inner = add(corner, scale({-a.normal.y, a.normal.x}, inset));
            (right ? a.end.plus : a.end.minus) = inner;
            (right ? b.start.plus : b.start.minus) = inner;
        }
        draw(a);
        polygon({outerA, outerB, inner}, 3);
    }

    void draw(const Strip& strip) {
        polygon({strip.start.minus, strip.end.minus, strip.end.plus, strip.start.plus}, 4);
    }

    void polygon(Polygon vertices, std::size_t count) {
        unsigned any = 0, common = 15;
        for (std::size_t i = 0; i < count; ++i) {
            const auto v = vertices[i];
            const unsigned code = (v.x < 0) | ((v.x > viewport_.x) << 1) |
                                  ((v.y < 0) << 2) | ((v.y > viewport_.y) << 3);
            any |= code;
            common &= code;
        }
        if (common) return;
        if (any) {
            Polygon scratch;
            count = clip(vertices, count, scratch, &LocalPoint::x, 0, true);
            count = clip(scratch, count, vertices, &LocalPoint::x, viewport_.x, false);
            count = clip(vertices, count, scratch, &LocalPoint::y, 0, true);
            count = clip(scratch, count, vertices, &LocalPoint::y, viewport_.y, false);
        }
        const auto gpu = [](LocalPoint p) { return GpuPoint{float(p.x), float(p.y)}; };
        for (std::size_t i = 2; i < count; ++i) {
            auto a = gpu(vertices[0]), b = gpu(vertices[i - 1]), c = gpu(vertices[i]);
            const double area = (double(b.x) - a.x) * (double(c.y) - a.y)
                              - (double(b.y) - a.y) * (double(c.x) - a.x);
            if (area == 0) continue;
            if (area < 0) std::swap(b, c);
            emit_(a, b, c);
            ++stats.triangles;
        }
    }

    LocalPoint viewport_;
    double radius_;
    Emit& emit_;
    std::optional<LocalPoint> last_;
    std::optional<Strip> pending_;
};

struct TrackPrefix {
    std::size_t points;
    std::optional<PlanePoint> endpoint;
};

struct TrackProjection {
    PlaneTransform plane;
    mir_screen_point axis;
    LocalPoint half, extent;

    std::optional<LocalPoint> centered(PlanePoint point) const {
        const auto p = plane.project(point);
        if (!p) return {};
        const LocalPoint screen{axis.x * p->x - axis.y * p->y,
                                axis.y * p->x + axis.x * p->y};
        if (!std::isfinite(screen.x) || !std::isfinite(screen.y)) return {};
        return screen;
    }

    std::optional<LocalPoint> project(PlanePoint point) const {
        const auto local = centered(point);
        if (!local) return {};
        return add(*local, half);
    }

    bool outside(const TrackBlock& block) const {
        const auto low = plane.project(block.low), high = plane.project(block.high);
        const auto& origin = plane.origin;
        const double scale = plane.pixelsPerTile;
        const bool beyond = low ? low->x > extent.x || low->y > extent.y :
            track_detail::separated(block.low.x, origin.x, scale, extent.x) ||
            track_detail::separated(block.low.y, origin.y, scale, extent.y);
        const bool before = high ? high->x < -extent.x || high->y < -extent.y :
            track_detail::separated(origin.x, block.high.x, scale, extent.x) ||
            track_detail::separated(origin.y, block.high.y, scale, extent.y);
        return beyond || before;
    }
};

inline std::optional<TrackProjection> projection(mir_camera_snapshot camera, LocalPoint viewport,
                                                  double padding) {
    auto valid = [](double size) { return size > 0 && size <= std::numeric_limits<float>::max(); };
    mir_screen_point zero{};
    if (!valid(viewport.x) || !valid(viewport.y) || !(padding >= 0 && padding <= std::numeric_limits<float>::max()) ||
        mir_camera_project(&camera, camera.center, &zero) != MIR_OK) return {};

    const auto& center = camera.center;
    const PlaneTransform plane{{{center.tile_x, center.fraction_x}, {center.tile_y, center.fraction_y}},
                               camera.pixels_per_unit};
    // Sample the camera's rotation once, including its exact quarter turns.
    camera.center = {};
    camera.pixels_per_unit = 1;
    mir_screen_point axis{};
    if (mir_camera_project(&camera, {1, 0, 0, 0}, &axis) != MIR_OK) return {};
    const auto half = track_detail::scale(viewport, .5);
    const auto padded = add(half, {padding, padding});
    const LocalPoint extent{padded.x * std::abs(axis.x) + padded.y * std::abs(axis.y),
                            padded.y * std::abs(axis.x) + padded.x * std::abs(axis.y)};
    return TrackProjection{plane, axis, half, extent};
}

// Emit clockwise triangles in top-left viewport pixels. Discard output on projection failure.
template<class Emit>
[[nodiscard]] std::optional<TrackStrokeStats> strokePrefix(const TrackSnapshot& track, TrackPrefix prefix,
        mir_camera_snapshot camera, LocalPoint viewport, double width, Emit&& emit) {
    if (!(width > 0 && width <= std::numeric_limits<float>::max())) return {};
    const double radius = width / 2;
    const auto view = projection(camera, viewport, radius);
    if (!view) return {};
    track_detail::Stroke stroke(viewport, radius, emit);
    auto push = [&](PlanePoint point) {
        const auto screen = view->project(point);
        return screen && stroke.push(*screen);
    };

    bool resume = true;
    for (std::size_t i = 0; i < track.blockCount(); ++i) {
        const auto first = i * TrackBlock::capacity;
        if (first > prefix.points || (first == prefix.points && !prefix.endpoint)) break;
        const auto& block = *track.block(i);
        if (view->outside(block)) {
            ++stroke.stats.blocksCulled;
            stroke.finish();
            resume = true;
            continue;
        }
        if (resume && block.incoming && !push(*block.incoming)) return {};
        resume = false;
        const auto count = std::min(block.points.size(), prefix.points - first);
        for (std::size_t j = 0; j < count; ++j) {
            if (block.starts[j]) stroke.finish();
            if (!push(block.points[j])) return {};
        }
        stroke.stats.pointsVisited += count;
        if (count < block.points.size() && prefix.endpoint) {
            if (!push(*prefix.endpoint)) return {};
            ++stroke.stats.pointsVisited;
        }
    }
    stroke.finish();
    return stroke.stats;
}

} // namespace track_detail

/// Emits clockwise triangles in top-left viewport pixels with the requested physical-pixel
/// stroke width. Discard any emitted triangles if projection fails and nullopt is returned.
template<class Emit>
[[nodiscard]] std::optional<TrackStrokeStats> strokeTrack(const TrackSnapshot& track,
        mir_camera_snapshot camera, LocalPoint viewport, double width, Emit&& emit) {
    return track_detail::strokePrefix(track, {track.pointCount(), {}}, camera, viewport, width, emit);
}

} // namespace mir
