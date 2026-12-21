/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/track_raster.hpp>

#include <algorithm>
#include <cmath>
#include <limits>
#include <span>

namespace mir {

/// A finite numeric breakpoint paired with a straight ARGB8 color.
struct TrackStop {
    double value;
    std::uint32_t argb;
};

/// Borrowed for one draw. Stops increase strictly. NaN marks a missing measurement
/// and selects missingColor for the full edge. Infinite measurements are invalid.
struct TrackGradient {
    std::span<const TrackStop> stops;
    std::span<const double> values;
    TrackSampling sampling;
    std::uint32_t missingColor;
};

namespace track_detail {

inline bool validGradient(const TrackGradient& gradient, const TrackSnapshot& track) {
    if (gradient.sampling != TrackSampling::edges && gradient.sampling != TrackSampling::vertices) return false;
    if (gradient.stops.size() < 2) return false;
    double previous = -std::numeric_limits<double>::infinity();
    for (auto stop : gradient.stops) {
        if (!std::isfinite(stop.value) || stop.value <= previous) return false;
        previous = stop.value;
    }
    const auto count = track.pointCount() -
        (gradient.sampling == TrackSampling::edges ? track.segmentCount() : 0);
    return gradient.values.size() == count &&
        std::none_of(gradient.values.begin(), gradient.values.end(), [](double v) { return std::isinf(v); });
}

inline std::uint32_t rampColor(std::span<const TrackStop> stops, double value) {
    const auto hi = std::lower_bound(stops.begin(), stops.end(), value,
        [](TrackStop stop, double x) { return stop.value < x; });
    if (hi == stops.end()) return stops.back().argb;
    if (hi == stops.begin() || hi->value == value) return hi->argb;
    const auto& lo = *(hi - 1);
    const double span = hi->value - lo.value;
    const double t = std::isfinite(span) ? (value - lo.value) / span :
        (value / 2 - lo.value / 2) / (hi->value / 2 - lo.value / 2);
    const double a = (lo.argb >> 24) * (1 - t), b = (hi->argb >> 24) * t;
    const auto alpha = std::uint32_t(std::round(a + b));
    if (!alpha) return 0;
    auto component = [&](int shift) {
        const auto x = (lo.argb >> shift) & 255, y = (hi->argb >> shift) & 255;
        return std::uint32_t(std::round((x * a + y * b) / (a + b))) << shift;
    };
    return (alpha << 24) | component(16) | component(8) | component(0);
}

struct GradientBrush {
    struct Pixel {
        std::uint64_t mask{};
        double squared = std::numeric_limits<double>::infinity();
        std::size_t visited = std::numeric_limits<std::size_t>::max();
        std::uint32_t argb{};
        bool visible{};
    };

    TrackGradient gradient;

    double sample(const ClippedEdge& edge, double t) const {
        if (gradient.sampling == TrackSampling::edges) return gradient.values[edge.segment];
        const double a = gradient.values[edge.vertex], b = gradient.values[edge.vertex + 1];
        if (std::isnan(a) || std::isnan(b)) return std::numeric_limits<double>::quiet_NaN();
        return std::lerp(a, b, std::lerp(edge.from.fraction, edge.to.fraction, t));
    }

    bool shade(Pixel& pixel, const ClippedEdge& edge, LocalPoint center) const {
        if (pixel.visited == edge.segment) return pixel.visible;
        pixel.visited = edge.segment;
        const auto d = subtract(edge.to.pixel, edge.from.pixel);
        const auto p = subtract(center, edge.from.pixel);
        const double length2 = d.x * d.x + d.y * d.y;
        const auto t = length2 ? std::clamp((p.x * d.x + p.y * d.y) / length2, 0., 1.) : 0.;
        const auto offset = subtract(p, scale(d, t));
        const auto squared = offset.x * offset.x + offset.y * offset.y;
        const auto value = sample(edge, t);
        const auto color = std::isnan(value) ? gradient.missingColor : rampColor(gradient.stops, value);
        pixel.visible = (color >> 24) != 0;
        if (pixel.visible && squared <= pixel.squared) {
            pixel.squared = squared;
            pixel.argb = color;
        }
        return pixel.visible;
    }

    std::uint32_t color(const Pixel& pixel) const { return pixel.argb; }
};

} // namespace track_detail

/// Draw a gradient with the same coverage and failure guarantees as solid rasterTrack.
/// Sample the nearest contributing edge at the pixel center, preferring later edges on ties.
/// The coverage budget includes the per-pixel source selection state.
[[nodiscard]] inline bool rasterTrack(const MeasuredTrack& path, mir_camera_snapshot camera,
        double width, TrackGradient gradient, TrackTarget target) {
    return track_detail::validGradient(gradient, path.snapshot()) &&
        track_detail::raster(path, camera, width, track_detail::GradientBrush{gradient}, target);
}

} // namespace mir
