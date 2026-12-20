/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/track_detail.hpp>
#include <mir/geometry/track_raster.hpp>

#include <cmath>
#include <optional>
#include <vector>

namespace mir {

/// Dash and gap lengths in pixels along the original projected path. Simplified chords
/// compress these intervals. Set both lengths to zero for a continuous line.
/// Positive offset advances dashes in source order. Reveal is the visible fraction
/// of the original cumulative path length. The fragment limit bounds work per traversal.
struct TrackPhase {
    double dash{}, gap{}, offset{}, reveal = 1;
    std::size_t fragmentLimit = 65536;
};

/// Immutable projection for one camera, viewport and width. Phase changes reuse the
/// visible edges. The source track can be released after preparation.
class TrackAnimation {
public:
    /// Clip once and keep at most edgeLimit projected edges. Reject overflow without truncation.
    [[nodiscard]] static std::optional<TrackAnimation> prepare(const MeasuredTrack& path,
            mir_camera_snapshot camera, LocalPoint viewport, double width, std::size_t edgeLimit) {
        return prepareEdges(path, nullptr, camera, viewport, width, edgeLimit);
    }

    /// Use retained source distances to anchor reveal and dash phase across detail changes.
    [[nodiscard]] static std::optional<TrackAnimation> prepare(const TrackDetail& detail,
            mir_camera_snapshot camera, LocalPoint viewport, double width, std::size_t edgeLimit) {
        return prepareEdges(detail.path(), &detail, camera, viewport, width, edgeLimit);
    }

    /// Camera used for clipping. Rebuild whenever the projection changes.
    [[nodiscard]] mir_camera_snapshot camera() const { return camera_; }

    /// Number of projected edges reused by every animation frame.
    [[nodiscard]] std::size_t edgeCount() const { return edges_.size(); }

private:
    friend class TrackFrame;
    friend bool rasterTrack(const TrackAnimation&, TrackPhase, std::uint32_t, TrackTarget);

    TrackAnimation(LocalPoint viewport, double width, mir_camera_snapshot camera, double length)
        : viewport_(viewport), width_(width), camera_(camera), length_(length) {}

    static std::optional<TrackAnimation> prepareEdges(const MeasuredTrack& path, const TrackDetail* detail,
            mir_camera_snapshot camera, LocalPoint viewport, double width, std::size_t edgeLimit) {
        if (!(width > 0) || !std::isfinite(width)) return {};
        const auto count = path.snapshot().pointCount();
        const auto length = detail && count ? detail->source(count - 1).distance : path.length();
        TrackAnimation result(viewport, width, camera, length);
        bool overflow = false;
        const auto stats = clipTrack(path, camera, viewport, width / 2, [&](ClippedEdge edge) {
            if (result.edges_.size() == edgeLimit) {
                overflow = true;
                return;
            }
            if (detail) {
                const auto a = detail->source(edge.vertex).distance;
                const auto b = detail->source(edge.vertex + 1).distance;
                edge.from.distance = std::lerp(a, b, edge.from.fraction);
                edge.to.distance = std::lerp(a, b, edge.to.fraction);
            }
            result.edges_.push_back(edge);
        });
        if (!stats || overflow) return {};
        return result;
    }

    static TrackSample at(const ClippedEdge& edge, double t) {
        const auto& a = edge.from;
        const auto& b = edge.to;
        return {{std::lerp(a.pixel.x, b.pixel.x, t), std::lerp(a.pixel.y, b.pixel.y, t)},
                std::lerp(a.fraction, b.fraction, t), std::lerp(a.distance, b.distance, t)};
    }

    template<class Emit>
    bool visit(TrackPhase phase, Emit emit) const {
        const auto period = phase.dash + phase.gap;
        const bool solid = phase.dash == 0 && phase.gap == 0;
        if (!(phase.reveal >= 0 && phase.reveal <= 1) || !std::isfinite(phase.offset) ||
            (!solid && (!(phase.dash > 0 && phase.gap > 0) || !std::isfinite(period)))) return false;
        const double tip = phase.reveal * length_;
        for (const auto& edge : edges_) {
            const double start = edge.from.distance, span = edge.to.distance - start;
            if (start >= tip && phase.reveal < 1) break;
            const double end = phase.reveal < 1 && span > 0 ? std::min(1., (tip - start) / span) : 1.;
            if (solid) {
                if (!phase.fragmentLimit) return false;
                --phase.fragmentLimit;
                emit(ClippedEdge{edge.segment, edge.vertex, edge.from, at(edge, end)});
                continue;
            }
            const double scale = camera_.pixels_per_unit;
            const double pixels = span > 0 ? span * scale :
                std::hypot(edge.to.pixel.x - edge.from.pixel.x, edge.to.pixel.y - edge.from.pixel.y);
            if (!(pixels > 0) || !std::isfinite(pixels) || !std::isfinite(start * scale)) return false;
            double offset = std::fmod(std::fmod(start * scale, period) - std::fmod(phase.offset, period), period);
            if (offset < 0) offset += period;
            for (double x = -offset; x < end * pixels;) {
                const double to = std::min(end, (x + phase.dash) / pixels);
                if (to > 0) {
                    if (!phase.fragmentLimit) return false;
                    --phase.fragmentLimit;
                    emit(ClippedEdge{edge.segment, edge.vertex, at(edge, std::max(0., x / pixels)), at(edge, to)});
                }
                if (!(x + period > x)) return false;
                x += period;
            }
        }
        return true;
    }

    bool draw(TrackPhase phase, std::uint32_t argb, TrackTarget target, track_detail::TrackIds ids) const {
        if (viewport_ != LocalPoint{double(target.width), double(target.height)}) return false;
        return track_detail::rasterEdges(width_, track_detail::SolidBrush{argb}, target, ids,
            [&](auto emit) { return visit(phase, emit); });
    }

    LocalPoint viewport_;
    double width_;
    mir_camera_snapshot camera_;
    double length_;
    std::vector<ClippedEdge> edges_;
};

/// Draw a straight ARGB8 stroke from a cached projection. Invalid phases and budget
/// exhaustion leave the target unchanged.
[[nodiscard]] inline bool rasterTrack(const TrackAnimation& path, TrackPhase phase,
                                      std::uint32_t argb, TrackTarget target) {
    return path.draw(phase, argb, target, {});
}

} // namespace mir
