/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../src/raster/perspective_tiles.hpp"
#include <cassert>

int main() {
    using namespace mir;
    mir_camera_snapshot pose{};
    pose.version = MIR_CAMERA_SNAPSHOT_VERSION;
    pose.pixels_per_unit = 100;
    pose.center = {1, 1, 0, 0};
    const auto plane = *Perspective::make(pose, 200, 200, 0);
    const auto matrix = *TileMatrix::localImage(512, 512, 256, 256);
    const TileBounds areas[]{{0,0,1,1}, {0,0,0,1}};
    const TilePlanLimits limit{4, 8};
    const auto full = planPlaneTiles(plane, 63, matrix, areas, limit);
    assert(full && full->tiles.size() == 4 && !full->truncated && full->work == 8);
    assert(!planPlaneTiles(plane, 64, matrix, areas, limit));
    const TileBounds invalid[]{{0,0,2,1}};
    assert(!planPlaneTiles(plane, 1, matrix, invalid, limit));
    pose.center.tile_x = INT64_MAX;
    const auto edge = *Perspective::make(pose, 200, 200, 0);
    assert(!planPlaneTiles(edge, 1, matrix, areas, limit));
}
