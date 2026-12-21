/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/track_measure.hpp>

#include <algorithm>
#include <cmath>
#include <optional>
#include <utility>

namespace mir {

/// Top-left screen pixels, fraction along the original edge and cumulative plane distance.
struct TrackSample {
    LocalPoint pixel;
    double fraction, distance;
};

/// Zero-based source edge (excluding gaps) and its first point (including all runs).
struct ClippedEdge {
    std::size_t segment, vertex;
    TrackSample from, to;
};

/// Counts exclude incoming points borrowed from the previous block.
struct TrackClipStats {
    std::size_t blocksCulled{}, pointsVisited{};
};

namespace track_detail {

struct Interval {
    double first = 0, last = 1;

    struct Boundary {
        double LocalPoint::*axis{};
        double value{};
    };
    Boundary entry, exit;

    bool intersect(double a, double b, double low, double high, double LocalPoint::*axis) {
        if (a == b) return a >= low && a <= high;
        if (a > b) std::swap(low, high);
        const double enter = (low - a) / (b - a), leave = (high - a) / (b - a);
        if (enter > first) {
            first = enter;
            entry = {axis, low};
        }
        if (leave < last) {
            last = leave;
            exit = {axis, high};
        }
        return first < last;
    }
};

// At extreme scales both clipping fractions can round to the same double.
// Solve the line in centered pixels before adding the viewport origin.
inline std::optional<ClippedEdge> distantEdge(LocalPoint a, LocalPoint b, LocalPoint half,
        double padding, MeasuredTrack::Position start, double end, std::size_t vertex) {
    if (std::min(a.x, b.x) > half.x + padding || std::max(a.x, b.x) < -half.x - padding ||
        std::min(a.y, b.y) > half.y + padding || std::max(a.y, b.y) < -half.y - padding) return {};
    const bool vertical = std::abs(b.y - a.y) > std::abs(b.x - a.x);
    if (vertical) {
        std::swap(a.x, a.y);
        std::swap(b.x, b.y);
        std::swap(half.x, half.y);
    }
    const double limit = half.x + padding, height = half.y + padding;
    double left = std::max(-limit, std::min(a.x, b.x));
    double right = std::min(limit, std::max(a.x, b.x));
    if (!(left < right)) return {};
    const double scale = std::scalbn(1., -std::ilogb(std::max(std::abs(a.x), std::abs(b.x))));
    const double ax = a.x * scale, bx = b.x * scale;
    const double product = ax * b.y;
    const double intercept = (std::fma(bx, a.y, -product) - std::fma(ax, b.y, -product)) / (bx - ax);
    const double slope = (b.y * scale - a.y * scale) / (bx - ax);
    if (slope == 0) {
        if (std::abs(intercept) > height) return {};
    } else {
        const double lower = (-height - intercept) / slope, upper = (height - intercept) / slope;
        left = std::max(left, std::min(lower, upper));
        right = std::min(right, std::max(lower, upper));
        if (!(left < right)) return {};
    }
    auto sample = [&](double x) {
        const double y = std::clamp(std::fma(x, slope, intercept), -height, height);
        LocalPoint pixel = add({x, y}, half);
        if (vertical) std::swap(pixel.x, pixel.y);
        const auto t = std::clamp((x * scale - ax) / (bx - ax), 0., 1.);
        return TrackSample{pixel, t, std::lerp(start.distance, end, t)};
    };
    if (a.x > b.x) std::swap(left, right);
    return ClippedEdge{start.edges, vertex, sample(left), sample(right)};
}

inline std::optional<ClippedEdge> clippedEdge(LocalPoint a, LocalPoint b, LocalPoint viewport,
        double padding, MeasuredTrack::Position start, double end, std::size_t vertex) {
    const auto half = scale(viewport, .5);
    if (std::max({std::abs(a.x), std::abs(a.y), std::abs(b.x), std::abs(b.y)}) > 0x1p40)
        return distantEdge(a, b, half, padding, start, end, vertex);
    a = add(a, half);
    b = add(b, half);
    Interval interval;
    const auto high = add(viewport, {padding, padding});
    if (a == b || !interval.intersect(a.x, b.x, -padding, high.x, &LocalPoint::x) ||
        !interval.intersect(a.y, b.y, -padding, high.y, &LocalPoint::y)) return {};
    auto sample = [&](double t, Interval::Boundary boundary) {
        LocalPoint pixel{std::clamp(std::lerp(a.x, b.x, t), -padding, high.x),
                         std::clamp(std::lerp(a.y, b.y, t), -padding, high.y)};
        if (boundary.axis) pixel.*boundary.axis = boundary.value;
        return TrackSample{pixel, t, std::lerp(start.distance, end, t)};
    };
    return ClippedEdge{start.edges, vertex, sample(interval.first, interval.entry),
                       sample(interval.last, interval.exit)};
}

} // namespace track_detail

/// Emit visible nondegenerate edges in source order. Padding expands each viewport side
/// in physical pixels. Discard all emitted data on invalid input or projection failure.
template<class Emit>
[[nodiscard]] std::optional<TrackClipStats> clipTrack(const MeasuredTrack& path,
        mir_camera_snapshot camera, LocalPoint viewport, double padding, Emit&& emit) {
    const auto view = track_detail::projection(camera, viewport, padding);
    if (!view) return {};
    TrackClipStats stats;
    const auto& track = path.snapshot();
    for (std::size_t i = 0; i < track.blockCount(); ++i) {
        const auto& block = *track.block(i);
        if (view->outside(block)) {
            ++stats.blocksCulled;
            continue;
        }
        auto position = path.offset(i);
        LocalPoint previous{};
        if (block.incoming) {
            const auto point = view->centered(*block.incoming);
            if (!point) return {};
            previous = *point;
        }
        for (std::size_t j = 0; j < block.points.size(); ++j) {
            const auto pixel = view->centered(block.points[j]);
            if (!pixel) return {};
            if (!block.starts[j]) {
                const auto delta = *track_detail::delta(block, j);
                const auto end = position.distance + std::hypot(delta.x, delta.y);
                const auto edge = track_detail::clippedEdge(previous, *pixel, viewport, padding,
                    position, end, i * TrackBlock::capacity + j - 1);
                if (edge) emit(*edge);
                position = {end, position.edges + 1};
            }
            previous = *pixel;
        }
        stats.pointsVisited += block.points.size();
    }
    return stats;
}

} // namespace mir
