/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/graphics/bgfx/bgfx_plane.hpp"
#include <cassert>

int main() {
    using namespace mir;
    uint64_t owner{};
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 800, 600, &owner) == MIR_BGFX_OK);
    mir_camera_snapshot pose{};
    pose.version = MIR_CAMERA_SNAPSHOT_VERSION;
    pose.pixels_per_unit = 100;
    pose.clockwise_degrees = 40;
    const auto view = *Perspective::make(pose, 800, 600, 55);
    const auto small = *Perspective::make(pose, 799, 600, 55);
    assert(submitPlane(owner, {{owner, 1}, small}, {}) == MIR_BGFX_INVALID);
    assert(submitPlane(owner, {{owner, 0}, view}, {}) == MIR_BGFX_INVALID);
    assert(submitPlane(owner, {{owner+1, 1}, view}, {}) == MIR_BGFX_STALE);
    assert(submitPlane(owner, {{owner, 1}, view}, {}) == MIR_BGFX_OK);
    const uint8_t white[]{255, 255, 255, 255};
    assert(mir_bgfx_raster_upload(owner, owner, 0, 1, 1, white, 4) == MIR_BGFX_OK);
    const PlanePatch patch{{-10,-10,0,0}, {10,10,0,0}, {0,0,1,1}};
    const auto quad = patch.place(view, 0, 255);
    assert(quad && submitPlane(owner, {{owner, 2}, view}, {&*quad, 1}) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}
