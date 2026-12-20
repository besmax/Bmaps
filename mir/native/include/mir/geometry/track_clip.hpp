/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/track_measure.hpp>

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

inline std::optional<ClippedEdge> clippedEdge(LocalPoint a, LocalPoint b, LocalPoint viewport,
        double padding, MeasuredTrack::Position start, double end, std::size_t vertex) {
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
            const auto point = view->project(*block.incoming);
            if (!point) return {};
            previous = *point;
        }
        for (std::size_t j = 0; j < block.points.size(); ++j) {
            const auto pixel = view->project(block.points[j]);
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
