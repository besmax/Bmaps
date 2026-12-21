/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../src/raster/perspective_tiles.hpp"
#include <algorithm>
#include <cassert>
#include <set>

using namespace mir;

int main() {
    mir_camera_snapshot pose{};
    pose.version = MIR_CAMERA_SNAPSHOT_VERSION;
    pose.pixels_per_unit = 100;
    pose.center = {4, 4, 0, 0};
    const auto matrix = *TileMatrix::webMercator(3, 256, 256, false);
    const TileBounds full[]{matrix.bounds()};
    const auto view = *Perspective::make(pose, 400, 200, 45);
    const auto plan = planPlaneTiles(view, 3, matrix, full, {64, 128});
    assert(plan && !plan->truncated);
    auto contains = [&](TileAddress address) {
        return std::any_of(plan->tiles.begin(), plan->tiles.end(),
                           [&](const auto& tile) { return tile.raw == address; });
    };
    assert(contains({0, 1}) && contains({7, 1}));
    assert(!contains({0, 4}) && !contains({7, 4}));
    for (int y = -100; y < 100; ++y) for (int x = -200; x < 200; ++x) {
        const auto hit = view.ground({x+.5, y+.5});
        assert(hit && contains({hit->tile_x, hit->tile_y}));
    }
    const auto exact = planPlaneTiles(view, 3, matrix, full, {plan->tiles.size(), 128});
    assert(exact && !exact->truncated);
    const auto limited = planPlaneTiles(view, 3, matrix, full, {64, 5});
    assert(limited && limited->truncated && limited->work == 5);
    const auto flat = *Perspective::make(pose, 400, 200, 0);
    const auto straight = planPlaneTiles(flat, 3, matrix, full, {8, 32});
    assert(straight && !straight->truncated && straight->tiles.size() == 8);

    pose.center = {0, 1, 0, 0};
    const auto repeat = *Perspective::make(pose, 400, 400, 0);
    const auto wrapped = *TileMatrix::webMercator(1, 256, 256, true);
    const TileBounds world[]{wrapped.bounds()};
    const auto copies = planPlaneTiles(repeat, 1, wrapped, world, {8, 32});
    assert(copies && !copies->truncated && copies->tiles.size() == 8);
    std::set<std::pair<int64_t, int64_t>> keys;
    for (const auto& tile : copies->tiles) {
        assert(tile.raw.y >= 0 && tile.raw.y <= 1);
        keys.emplace(tile.canonical.x, tile.canonical.y);
    }
    assert(keys.size() == 4);
}
