/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_detail.hpp>

#include <cassert>

using namespace mir;

int main() {
    TrackBlocks blocks;
    for (int i = 0; i < 100001; ++i) assert(blocks.append({{i, 0}, {0, 0}}));
    const auto full = *MeasuredTrack::prepare(blocks.snapshot());
    std::vector<double> samples(100001, 12);
    samples[50000] = 45;
    const auto reduced = TrackDetail::prepare(full, {0.25, 0.1}, samples);
    assert(reduced && reduced->path().snapshot().pointCount() < 500);
    assert(reduced->path().length() == full.length());
    const auto peak = std::find(reduced->values().begin(), reduced->values().end(), 45.);
    assert(peak != reduced->values().end());
    const auto index = peak - reduced->values().begin();
    assert(reduced->source(index).vertex == 50000);
    assert(reduced->source(index).distance == 50000);
    assert(reduced->source(index + 1).vertex == 50001);
    samples[50000] = NAN;
    auto missing = TrackDetail::prepare(full, {.5, 1e6}, samples);
    assert(missing);
    const auto values = missing->values();
    for (std::size_t i = 0; i < values.size(); ++i) {
        if (!std::isnan(values[i])) continue;
        assert(missing->source(i - 1).vertex == 49999 && missing->source(i + 1).vertex == 50001);
    }

    TrackBlocks runs;
    for (int i = 0; i < 6; ++i) assert(runs.append({{i, 0}, {i == 1 ? 1 : 0, 0}}, i == 3));
    const auto line = *MeasuredTrack::prepare(runs.snapshot());
    const double edges[]{0, 0, 10, 11};
    const auto coarse = TrackDetail::prepare(line, {2, 0}, edges, TrackSampling::edges);
    assert(coarse && coarse->path().snapshot().segmentCount() == 2);
    assert(coarse->path().snapshot().pointCount() == 5 && coarse->values().size() == 3);
    assert(coarse->values()[1] == 10 && coarse->values()[2] == 11);
    assert(coarse->source(1).distance == 2 * std::sqrt(2.));
    assert(coarse->source(2).distance == coarse->source(1).distance);
    assert(coarse->source(2).edgeOffset == 2);
    const auto fine = TrackDetail::prepare(line, {.25, 0});
    assert(fine && fine->path().snapshot().pointCount() == 5);
    assert(!TrackDetail::prepare(line, {-1, 0}));
    assert(!TrackDetail::prepare(line, {1, 0}, edges));
}
