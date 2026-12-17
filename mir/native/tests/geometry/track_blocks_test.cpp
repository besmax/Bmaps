/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_blocks.hpp>

#include <algorithm>
#include <cassert>
#include <cmath>
#include <limits>
#include <vector>
#include <thread>

namespace {
using namespace mir;

constexpr mir_camera_snapshot camera{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
constexpr LocalPoint viewport{100, 80};

PlanePoint point(std::int64_t x, std::int64_t y = 0) {
    return {{x, 0}, {y, 0}};
}

void append(TrackBlocks& track, PlanePoint p, bool start = false) {
    const bool added = track.append(p, start);
    assert(added);
}

struct Mesh {
    std::vector<GpuPoint> vertices;
    double area{};
    TrackStrokeStats stats{};

    explicit Mesh(const TrackSnapshot& snapshot, mir_camera_snapshot view = camera, double width = 4) {
        auto result = strokeTrack(snapshot, view, viewport, width, [&](GpuPoint a, GpuPoint b, GpuPoint c) {
            for (auto v : {a, b, c}) {
                assert(v.x >= 0 && v.x <= viewport.x && v.y >= 0 && v.y <= viewport.y);
                vertices.push_back(v);
            }
            const double twice = (b.x-a.x)*(c.y-a.y) - (b.y-a.y)*(c.x-a.x);
            assert(twice > 0);
            area += twice / 2;
        });
        assert(result && result->triangles * 3 == vertices.size());
        stats = *result;
    }

    bool has(float x, float y) const {
        return std::any_of(vertices.begin(), vertices.end(), [&](GpuPoint p) {
            return p.x == x && p.y == y;
        });
    }
};

void immutableSnapshots() {
    TrackBlocks track;
    const auto empty = track.snapshot();
    append(track, point(-1));
    const auto first = track.snapshot();
    assert(first.block(0) == track.snapshot().block(0));
    assert(!track.append({{0, 1}, {}}, true));
    assert(!track.append({{}, {0, std::numeric_limits<double>::quiet_NaN()}}));
    assert(first.block(0) == track.snapshot().block(0));
    append(track, point(1));
    const auto second = track.snapshot();
    assert(empty.pointCount() == 0 && empty.blockCount() == 0 && empty.segmentCount() == 0);
    assert(first.pointCount() == 1 && first.block(0)->points.size() == 1);
    assert(first.block(0) != second.block(0));
    assert(second.segmentCount() == 1 && second.pointCount() == 2);
    assert(Mesh(first).vertices.empty() && Mesh(second).area == 8);
    append(track, point(10), true);
    append(track, point(20));
    const auto split = track.snapshot();
    assert(split.segmentCount() == 2 && split.pointCount() == 4);
    assert(Mesh(split).area == 48);
    assert(Mesh(second).area == 8);
}

void blockBoundary(bool start) {
    TrackBlocks track;
    for (std::size_t i = 1; i < TrackBlocks::capacity; ++i) append(track, point(-20));
    append(track, point(0));
    const auto full = track.snapshot();
    assert(full.blockCount() == 1 && Mesh(full).area == 80);
    append(track, point(0, 20), start);
    const auto next = track.snapshot();
    assert(next.blockCount() == 2 && next.block(0) == full.block(0));
    assert(next.block(1)->points.size() == 1);
    assert(next.segmentCount() == (start ? 2 : 1));
    const Mesh mesh(next);
    if (start) {
        assert(mesh.area == 80);
    } else {
        // The inside corner is covered once. A bevel cuts off half the outer square.
        assert(mesh.area == 158 && mesh.has(52, 40) && mesh.has(50, 38));
    }
    append(track, point(0, 30));
    const auto extended = track.snapshot();
    assert(extended.block(0) == full.block(0) && extended.block(1) != next.block(1));
    assert(Mesh(full).area == 80 && Mesh(next).area == mesh.area);
    assert(Mesh(extended).area == mesh.area + 40);
}

void clippingAndCulling() {
    TrackBlocks track;
    for (std::size_t i = 0; i < TrackBlocks::capacity; ++i) append(track, point(-200));
    append(track, point(200));
    const Mesh horizontal(track.snapshot());
    assert(horizontal.stats.blocksCulled == 1 && horizontal.stats.pointsVisited == 1);
    assert(horizontal.area == 400 && horizontal.has(0, 38) && horizontal.has(100, 42));
    auto rotated = camera;
    rotated.clockwise_degrees = 90;
    const Mesh vertical(track.snapshot(), rotated);
    assert(vertical.area == 320 && vertical.has(48, 0) && vertical.has(52, 80));

    TrackBlocks edge;
    append(edge, point(-100, -41));
    append(edge, point(100, -41));
    assert(Mesh(edge.snapshot()).area == 100);

    TrackBlocks diagonal;
    append(diagonal, point(-100, -100));
    append(diagonal, point(100, 100));
    const Mesh clipped(diagonal.snapshot());
    assert(std::abs(clipped.area - 320 * std::sqrt(2.)) < .001);

    TrackBlocks broken;
    append(broken, point(-200));
    append(broken, point(200), true);
    append(broken, point(200));
    assert(Mesh(broken.snapshot()).vertices.empty());
}

void splitCoordinates() {
    constexpr auto high = std::numeric_limits<std::int64_t>::max();
    constexpr auto low = std::numeric_limits<std::int64_t>::min();
    auto view = camera;
    view.center = {high, low, 0, .5};
    view.pixels_per_unit = 1024;
    TrackBlocks track;
    append(track, {{high - 1, 1 - 1./4096}, {low, .5}});
    append(track, {{high, 1./4096}, {low, .5}});
    const Mesh mesh(track.snapshot(), view, .5);
    assert(mesh.has(49.75, 39.75) && mesh.has(50.25, 40.25) && mesh.area == .25);
}

void invalidFrames() {
    TrackBlocks track;
    append(track, point(-10));
    append(track, point(10));
    const auto snapshot = track.snapshot();
    auto reject = [](GpuPoint, GpuPoint, GpuPoint) { assert(false); };
    assert(!strokeTrack(snapshot, camera, {}, 1, reject));
    assert(!strokeTrack(snapshot, camera, viewport, 0, reject));
    assert(!strokeTrack(snapshot, camera, viewport, std::numeric_limits<double>::infinity(), reject));
    auto invalid = camera;
    invalid.pixels_per_unit = 0;
    assert(!strokeTrack(snapshot, invalid, viewport, 1, reject));
}

void distantBlockDoesNotDiscardVisibleStroke() {
    auto view = camera;
    view.center.tile_x = INT64_MAX;
    TrackBlocks track;
    for (std::size_t i = 1; i < TrackBlocks::capacity; ++i)
        append(track, point(INT64_MAX - 10));
    append(track, point(INT64_MAX));
    append(track, point(INT64_MIN), true);
    append(track, point(INT64_MIN + 1));
    const Mesh mesh(track.snapshot(), view);
    assert(mesh.stats.blocksCulled == 1 && mesh.stats.pointsVisited == TrackBlocks::capacity);
    assert(mesh.area == 40);

    // At this scale the unrepresentable block is inside the viewport.
    view.pixels_per_unit = 0x1p-62;
    assert(!strokeTrack(track.snapshot(), view, viewport, 4, [](GpuPoint, GpuPoint, GpuPoint) {}));

    TrackBlocks nearby;
    append(nearby, {{3, 0x1p-60}, {}});
    view = camera;
    view.pixels_per_unit = 20;
    assert(Mesh(nearby.snapshot(), view).stats.blocksCulled == 1);
}

void millionPoints() {
    constexpr std::size_t count = 1'000'000;
    const auto snapshot = [] {
        TrackBlocks track;
        for (std::size_t i = 0; i < count; ++i) append(track, point(i));
        const auto before = track.snapshot();
        append(track, point(count));
        const auto after = track.snapshot();
        for (std::size_t i = 0; i < count / TrackBlocks::capacity; ++i)
            assert(before.block(i) == after.block(i));
        return before;
    }();
    assert(snapshot.pointCount() == count && snapshot.segmentCount() == 1);
    assert(snapshot.blockCount() == (count + TrackBlocks::capacity - 1) / TrackBlocks::capacity);
    assert(snapshot.block(snapshot.blockCount() - 1)->points.back() == point(count - 1));
    auto view = camera;
    view.center.tile_x = count / 2;
    const Mesh mesh(snapshot, view);
    assert(mesh.stats.blocksCulled >= snapshot.blockCount() - 2);
    assert(mesh.stats.pointsVisited <= 2 * TrackBlocks::capacity && mesh.area == 400);

    view.pixels_per_unit = 1./16384;
    auto all = strokeTrack(snapshot, view, viewport, 2, [](GpuPoint, GpuPoint, GpuPoint) {});
    assert(all && all->pointsVisited == count && all->triangles == 2 * (count - 1));
}
} // namespace

void concurrentSnapshotRelease() {
    TrackBlocks track;
    for (int i = 0; i < 32; ++i) {
        auto snapshot = track.snapshot();
        std::thread reader([snapshot = std::move(snapshot), i] {
            for (int j = 0; j < i; ++j) assert(snapshot.block(j)->points.size() == TrackBlock::capacity);
        });
        for (int j = 0; j < 512; ++j) append(track, point(i * 512 + j));
        reader.join();
    }
}

int main() {
    concurrentSnapshotRelease();
    immutableSnapshots();
    blockBoundary(false);
    blockBoundary(true);
    clippingAndCulling();
    distantBlockDoesNotDiscardVisibleStroke();
    splitCoordinates();
    invalidFrames();
    millionPoints();
}
