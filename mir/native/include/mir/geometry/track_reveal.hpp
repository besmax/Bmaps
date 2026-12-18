/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/track_blocks.hpp>

namespace mir {

/// Index once per immutable track. Each sample searches block lengths, then at most one block.
class TrackReveal {
public:
    [[nodiscard]] static std::optional<TrackReveal> prepare(const TrackSnapshot& track) {
        TrackReveal path(track);
        double length = 0;
        for (std::size_t i = 0; i < track.blockCount(); ++i) {
            const auto& block = *track.block(i);
            for (std::size_t j = 0; j < block.points.size(); ++j) {
                if (block.starts[j]) continue;
                const auto edge = delta(block, j);
                if (!edge) return {};
                length += std::hypot(edge->x, edge->y);
            }
            path.ends_.push_back(length);
        }
        return path;
    }

    template<class Emit>
    [[nodiscard]] std::optional<TrackStrokeStats> stroke(double reveal, mir_camera_snapshot camera,
            LocalPoint viewport, double width, Emit&& emit) const {
        if (!(reveal >= 0 && reveal <= 1)) return {};
        if (reveal == 1) return strokeTrack(track_, camera, viewport, width, emit);
        const auto cut = prefix(reveal);
        if (!cut) return {};
        return track_detail::strokePrefix(track_, *cut, camera, viewport, width, emit);
    }

private:
    explicit TrackReveal(const TrackSnapshot& track) : track_(track) {}

    static PlanePoint previous(const TrackBlock& block, std::size_t index) {
        return index ? block.points[index - 1] : *block.incoming;
    }

    static std::optional<LocalPoint> delta(const TrackBlock& block, std::size_t index) {
        return PlaneTransform{previous(block, index), 1}.project(block.points[index]);
    }

    std::optional<track_detail::TrackPrefix> prefix(double reveal) const {
        using track_detail::TrackPrefix;
        if (ends_.empty() || reveal == 0 || ends_.back() == 0) return TrackPrefix{0, {}};
        const double goal = reveal * ends_.back();
        const auto index = std::size_t(std::lower_bound(ends_.begin(), ends_.end(), goal) - ends_.begin());
        double length = index ? ends_[index - 1] : 0;
        const auto& block = *track_.block(index);
        for (std::size_t j = 0; j < block.points.size(); ++j) {
            if (block.starts[j]) continue;
            const auto edge = *delta(block, j);
            const double distance = std::hypot(edge.x, edge.y);
            const double end = length + distance;
            if (end >= goal) {
                const auto count = index * TrackBlock::capacity + j;
                if (end == goal) return TrackPrefix{count + 1, {}};
                const bool nearStart = goal - length <= end - goal;
                const auto origin = nearStart ? previous(block, j) : block.points[j];
                const auto fraction = (goal - (nearStart ? length : end)) / distance;
                const auto tip = PlaneTransform{origin, 1}.unproject(track_detail::scale(edge, fraction));
                if (!tip) return {};
                return TrackPrefix{count, tip};
            }
            length = end;
        }
        return {};
    }

    TrackSnapshot track_;
    std::vector<double> ends_;
};

} // namespace mir
