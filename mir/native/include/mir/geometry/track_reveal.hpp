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

/// Index once per immutable track. Each sample searches block lengths, then at most one block.
class TrackReveal {
public:
    [[nodiscard]] static std::optional<TrackReveal> prepare(const TrackSnapshot& track) {
        auto measured = MeasuredTrack::prepare(track);
        if (!measured) return {};
        return TrackReveal(std::move(*measured));
    }

    template<class Emit>
    [[nodiscard]] std::optional<TrackStrokeStats> stroke(double reveal, mir_camera_snapshot camera,
            LocalPoint viewport, double width, Emit&& emit) const {
        if (!(reveal >= 0 && reveal <= 1)) return {};
        if (reveal == 1) return strokeTrack(track_.snapshot(), camera, viewport, width, emit);
        const auto cut = prefix(reveal);
        if (!cut) return {};
        return track_detail::strokePrefix(track_.snapshot(), *cut, camera, viewport, width, emit);
    }

private:
    explicit TrackReveal(MeasuredTrack track) : track_(std::move(track)) {}

    std::optional<track_detail::TrackPrefix> prefix(double reveal) const {
        using track_detail::TrackPrefix;
        if (reveal == 0 || track_.length() == 0) return TrackPrefix{0, {}};
        const double goal = reveal * track_.length();
        const auto index = track_.blockAt(goal);
        double length = track_.offset(index).distance;
        const auto& block = *track_.snapshot().block(index);
        for (std::size_t j = 0; j < block.points.size(); ++j) {
            if (block.starts[j]) continue;
            const auto edge = *track_detail::delta(block, j);
            const double distance = std::hypot(edge.x, edge.y);
            const double end = length + distance;
            if (end >= goal) {
                const auto count = index * TrackBlock::capacity + j;
                if (end == goal) return TrackPrefix{count + 1, {}};
                const bool nearStart = goal - length <= end - goal;
                const auto origin = nearStart ? track_detail::previous(block, j) : block.points[j];
                const auto fraction = (goal - (nearStart ? length : end)) / distance;
                const auto tip = PlaneTransform{origin, 1}.unproject(track_detail::scale(edge, fraction));
                if (!tip) return {};
                return TrackPrefix{count, tip};
            }
            length = end;
        }
        return {};
    }

    MeasuredTrack track_;
};

} // namespace mir
