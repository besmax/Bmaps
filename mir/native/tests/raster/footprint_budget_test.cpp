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
    pose.pixels_per_unit = 0x1p-18;
    pose.center = {1 << 30, 1 << 30, 0, 0};
    const auto view = *Perspective::make(pose, 400, 200, 45);
    const auto matrix = *TileMatrix::webMercator(31, 256, 256, false);
    const auto far = *view.ground({-200, -100});
    const auto near = *view.ground({-200, 100});
    // A coarse, conservative envelope is required when the grid spans
    // millions of tiles. The sparse coverage bounds still cap traversal.
    const TileBounds sparse[]{{far.tile_x, near.tile_y-1, far.tile_x+5, near.tile_y-1}};
    const auto plan = planPlaneTiles(view, 31, matrix, sparse, {2, 8});
    assert(plan && plan->truncated && plan->tiles.size() == 2 && plan->work == 4);
    const auto limited = planPlaneTiles(view, 31, matrix, sparse, {8, 2});
    assert(limited && limited->truncated && limited->tiles.size() == 1 && limited->work == 2);
}
