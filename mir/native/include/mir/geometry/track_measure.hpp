/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/track_blocks.hpp>

#include <algorithm>
#include <cmath>
#include <optional>
#include <vector>

namespace mir {

namespace track_detail {

inline PlanePoint previous(const TrackBlock& block, std::size_t index) {
    return index ? block.points[index - 1] : *block.incoming;
}

inline std::optional<LocalPoint> delta(const TrackBlock& block, std::size_t index) {
    return PlaneTransform{previous(block, index), 1}.project(block.points[index]);
}

} // namespace track_detail

/// Vertex samples interpolate along original edges. Edge samples skip breaks.
enum class TrackSampling { vertices, edges };

/// Immutable snapshot with cumulative plane lengths and source edge counts at block boundaries.
class MeasuredTrack {
public:
    /// Zero-length edges advance edges only. Breaks advance neither field.
    struct Position {
        double distance{};
        std::size_t edges{};
    };

    /// Scan once. Reject edges whose split-coordinate delta cannot be represented.
    [[nodiscard]] static std::optional<MeasuredTrack> prepare(const TrackSnapshot& track) {
        MeasuredTrack path(track);
        path.offsets_.reserve(track.blockCount() + 1);
        Position position;
        path.offsets_.push_back(position);
        for (std::size_t i = 0; i < track.blockCount(); ++i) {
            const auto& block = *track.block(i);
            for (std::size_t j = 0; j < block.points.size(); ++j) {
                if (block.starts[j]) continue;
                const auto edge = track_detail::delta(block, j);
                if (!edge) return {};
                position.distance += std::hypot(edge->x, edge->y);
                if (!std::isfinite(position.distance)) return {};
                ++position.edges;
            }
            path.offsets_.push_back(position);
        }
        return path;
    }

    /// Source blocks retained by this index.
    [[nodiscard]] const TrackSnapshot& snapshot() const { return track_; }

    /// Sum of edge lengths in plane units across all runs.
    [[nodiscard]] double length() const { return offsets_.back().distance; }

    /// Prefix before the incoming edge of block i, or totals at blockCount().
    [[nodiscard]] Position offset(std::size_t i) const { return offsets_.at(i); }

    /// First block whose cumulative end reaches distance, or blockCount() past the end or for NaN.
    [[nodiscard]] std::size_t blockAt(double distance) const {
        if (std::isnan(distance)) return track_.blockCount();
        const auto first = offsets_.begin() + 1;
        return std::lower_bound(first, offsets_.end(), distance,
            [](Position p, double goal) { return p.distance < goal; }) - first;
    }

private:
    explicit MeasuredTrack(const TrackSnapshot& track) : track_(track) {}

    TrackSnapshot track_;
    std::vector<Position> offsets_;
};

} // namespace mir
