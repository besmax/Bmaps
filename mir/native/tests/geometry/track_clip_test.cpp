/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_clip.hpp>

#include <cassert>
#include <limits>
#include <vector>

using namespace mir;

namespace {
constexpr mir_camera_snapshot camera{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};

void add(TrackBlocks& track, std::int64_t x, std::int64_t y = 0, bool start = false) {
    assert(track.append({{x, 0}, {y, 0}}, start));
}

void fractionsAndGaps() {
    TrackBlocks track;
    add(track, -20);
    add(track, 20);
    add(track, 0, -20, true);
    add(track, 0, -20);
    add(track, 0, 20);
    const auto path = MeasuredTrack::prepare(track.snapshot());
    assert(path && path->length() == 80);
    std::vector<ClippedEdge> edges;
    const auto stats = clipTrack(*path, camera, {20, 20}, 0, [&](auto e) { edges.push_back(e); });
    assert(stats && edges.size() == 2);
    assert(edges[0].segment == 0 && edges[0].vertex == 0);
    assert(edges[1].segment == 2 && edges[1].vertex == 3);
    assert(edges[0].from.pixel == LocalPoint(0, 10) && edges[0].to.pixel == LocalPoint(20, 10));
    assert(edges[1].from.pixel == LocalPoint(10, 0) && edges[1].to.pixel == LocalPoint(10, 20));
    assert(edges[0].from.fraction == .25 && edges[1].to.fraction == .75);
    assert(edges[0].from.distance == 10 && edges[1].to.distance == 70);

    auto rotated = camera;
    rotated.clockwise_degrees = 90;
    rotated.pixels_per_unit = 2;
    edges.clear();
    assert(clipTrack(*path, rotated, {24, 16}, 2, [&](auto e) { edges.push_back(e); }));
    assert(edges.size() == 2);
    assert(edges[0].from.pixel == LocalPoint(12, -2));
    assert(edges[0].from.distance == 15 && edges[0].to.distance == 25);
    assert(edges[1].from.pixel == LocalPoint(26, 8));
}

void cullingKeepsIncomingEdges() {
    TrackBlocks track;
    for (int i = 0; i < 512; ++i) add(track, i - 600);
    add(track, 11);
    add(track, 12);
    auto path = MeasuredTrack::prepare(track.snapshot());
    assert(path);
    add(track, 0);
    std::vector<ClippedEdge> edges;
    auto stats = clipTrack(*path, camera, {10, 10}, 0, [&](auto e) { edges.push_back(e); });
    assert(stats && stats->blocksCulled == 1 && stats->pointsVisited == 2);
    assert(edges.size() == 1 && edges[0].segment == 511);
    assert(edges[0].from.distance == 595 && edges[0].to.distance == 605);
    assert(edges[0].from.pixel.x == 0 && edges[0].to.pixel.x == 10);
}

void largeOriginAndInvalidInputs() {
    const auto x = std::numeric_limits<std::int64_t>::max() - 3;
    TrackBlocks track;
    add(track, x);
    add(track, x + 2);
    auto view = camera;
    view.center.tile_x = x + 1;
    auto path = MeasuredTrack::prepare(track.snapshot());
    assert(path);
    int count = 0;
    assert(clipTrack(*path, view, {8, 8}, 0, [&](auto e) {
        ++count;
        assert(e.from.pixel.x == 3 && e.to.pixel.x == 5);
        assert(e.from.fraction == 0 && e.to.fraction == 1);
    }));
    assert(count == 1);
    auto reject = [](auto) { assert(false); };
    assert(!clipTrack(*path, view, {0, 8}, 0, reject));
    assert(!clipTrack(*path, view, {8, 8}, -1, reject));
    view.pixels_per_unit = 0;
    assert(!clipTrack(*path, view, {8, 8}, 0, reject));
}
}

int main() {
    fractionsAndGaps();
    cullingKeepsIncomingEdges();
    largeOriginAndInvalidInputs();
}
