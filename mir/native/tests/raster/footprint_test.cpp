/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../src/raster/perspective_tiles.hpp"
#include <cassert>
#include <set>

using namespace mir;

int main() {
    const auto matrix = *TileMatrix::webMercator(4, 256, 256, true);
    const TileBounds full[]{matrix.bounds()};
    mir_camera_snapshot pose{};
    pose.version = MIR_CAMERA_SNAPSHOT_VERSION;
    pose.pixels_per_unit = 19;
    pose.center = {INT64_MIN+2, 8, 0, 0};
    const auto extreme = *Perspective::make(pose, 76, 38, 0);
    const auto boundary = planPlaneTiles(extreme, 4, matrix, full, {8, 20});
    assert(boundary && boundary->tiles.size() == 8);
    pose.center = {-1, 8, .25, .75};
    for (double bearing : {-120., -45., 0., 90., 135., 200.}) {
        pose.clockwise_degrees = bearing;
        for (double pitch : {0., 10., 35., 55.}) {
            const auto view = *Perspective::make(pose, 101, 81, pitch);
            const auto plan = planPlaneTiles(view, 4, matrix, full, {512, 1024});
            assert(plan && !plan->truncated);
            std::set<std::pair<int64_t, int64_t>> placed;
            for (const auto& tile : plan->tiles) placed.emplace(tile.raw.x, tile.raw.y);
            for (int y = -40; y <= 40; ++y) for (int x = -50; x <= 50; ++x) {
                const auto hit = view.ground({double(x), double(y)});
                assert(hit);
                if (matrix.address(hit->tile_x, hit->tile_y))
                    assert(placed.contains({hit->tile_x, hit->tile_y}));
            }
        }
    }
}
