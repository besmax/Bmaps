/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/track_measure.hpp>

#include <array>
#include <cmath>
#include <optional>
#include <span>
#include <vector>

namespace mir {

/// Maximum deviation in plane units and absolute error in vertex sample units.
/// Divide the pixel tolerance by the largest pixels-per-unit scale that will reuse this detail.
struct TrackTolerance {
    double plane, value;
};

/// Original point, number of preceding edges and cumulative original length at a retained vertex.
struct TrackSource {
    std::size_t vertex, edgeOffset;
    double distance;
};

namespace track_detail {

struct Reduction {
    TrackTolerance tolerance;
    std::span<const double> values;
    TrackSampling sampling;
    TrackBlocks output;
    std::vector<TrackSource> sources;
    std::vector<double> samples;
    std::array<TrackSource, TrackBlock::capacity> offsets;

    bool retain(const TrackBlock& block, std::size_t i) {
        const auto source = offsets[i];
        if (!output.append(block.points[i], block.starts[i])) return false;
        sources.push_back(source);
        if (!values.empty()) {
            if (sampling == TrackSampling::vertices) samples.push_back(values[source.vertex]);
            else if (!block.starts[i]) samples.push_back(values[source.edgeOffset - 1]);
        }
        return true;
    }

    bool fitsValue(const TrackSource& a, const TrackSource& b, const TrackSource& p, double t) const {
        if (values.empty()) return true;
        if (sampling == TrackSampling::edges) {
            const auto first = values[a.edgeOffset], current = values[p.edgeOffset];
            return first == current || (std::isnan(first) && std::isnan(current));
        }
        if (std::isnan(values[a.vertex]) || std::isnan(values[b.vertex])) return false;
        const auto expected = std::lerp(values[a.vertex], values[b.vertex], t);
        return std::abs(values[p.vertex] - expected) <= tolerance.value;
    }

    bool fits(const TrackBlock& block, std::size_t first, std::size_t last) const {
        const PlaneTransform plane{block.points[first], 1};
        const auto d = plane.project(block.points[last]);
        const auto a = offsets[first], b = offsets[last];
        if (!d || b.distance <= a.distance) return false;
        const double length2 = d->x * d->x + d->y * d->y;
        if (!length2) return false;
        double previous = 0;
        for (auto i = first + 1; i < last; ++i) {
            const auto point = plane.project(block.points[i]);
            if (!point) return false;
            const auto t = (point->x * d->x + point->y * d->y) / length2;
            if (!(t > previous && t < 1) || !fitsValue(a, b, offsets[i], t)) return false;
            const auto error = subtract(*point, scale(*d, t));
            if (std::hypot(error.x, error.y) > tolerance.plane) return false;
            previous = t;
        }
        return true;
    }

    // Bisect within one block so even an adversarial zigzag has at most nine levels.
    bool reduce(const TrackBlock& block, std::size_t first, std::size_t last) {
        if (first == last) return true;
        if (first + 1 == last || fits(block, first, last)) return retain(block, last);
        const auto mid = first + (last - first) / 2;
        return reduce(block, first, mid) && reduce(block, mid, last);
    }

    bool append(const MeasuredTrack& path, std::size_t index) {
        const auto& block = *path.snapshot().block(index);
        auto position = path.offset(index);
        for (std::size_t j = 0; j < block.points.size(); ++j) {
            if (!block.starts[j]) {
                const auto edge = *delta(block, j);
                position.distance += std::hypot(edge.x, edge.y);
                ++position.edges;
            }
            offsets[j] = {index * TrackBlock::capacity + j, position.edges, position.distance};
        }
        for (std::size_t first = 0; first < block.points.size();) {
            auto next = first + 1;
            while (next < block.points.size() && !block.starts[next]) ++next;
            if (!retain(block, first) || !reduce(block, first, next - 1)) return false;
            first = next;
        }
        return true;
    }
};

} // namespace track_detail

/// Camera-independent reduced geometry for one tolerance and channel. Keeps run and block
/// boundaries, coincident points and changes of per-edge values. Reuse across pans and rotation.
class TrackDetail {
public:
    /// Empty values select geometry alone. NaN marks missing data and prevents vertex merging.
    [[nodiscard]] static std::optional<TrackDetail> prepare(const MeasuredTrack& path,
            TrackTolerance tolerance, std::span<const double> values = {},
            TrackSampling sampling = TrackSampling::vertices) {
        if (sampling != TrackSampling::vertices && sampling != TrackSampling::edges) return {};
        const auto& track = path.snapshot();
        if (!(tolerance.plane >= 0 && tolerance.value >= 0) ||
            !std::isfinite(tolerance.plane) || !std::isfinite(tolerance.value)) return {};
        const auto count = track.pointCount() - (sampling == TrackSampling::edges ? track.segmentCount() : 0);
        if (!values.empty() && values.size() != count) return {};
        for (const auto value : values) if (std::isinf(value)) return {};
        track_detail::Reduction reduction{tolerance, values, sampling, {}, {}, {}, {}};
        for (std::size_t i = 0; i < track.blockCount(); ++i) {
            if (!reduction.append(path, i)) return {};
        }
        auto result = MeasuredTrack::prepare(reduction.output.snapshot());
        if (!result) return {};
        return TrackDetail(std::move(*result), std::move(reduction));
    }

    /// Reduced path for clipping and drawing. Its length is the sum of reduced chord lengths.
    [[nodiscard]] const MeasuredTrack& path() const { return path_; }

    /// Samples aligned with the reduced path in the input sampling mode.
    [[nodiscard]] std::span<const double> values() const { return values_; }

    /// Maps a retained vertex index back to the original path.
    [[nodiscard]] TrackSource source(std::size_t index) const { return sources_.at(index); }

private:
    TrackDetail(MeasuredTrack path, track_detail::Reduction&& reduction)
        : path_(std::move(path)), values_(std::move(reduction.samples)), sources_(std::move(reduction.sources)) {}

    MeasuredTrack path_;
    std::vector<double> values_;
    std::vector<TrackSource> sources_;
};

} // namespace mir
