/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_raster.h>
#include <cassert>

int main() {
    uint64_t owner{};
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 128, 64, &owner) == MIR_BGFX_OK);
    constexpr uint8_t pixel[]{0, 40, 0, 100};
    assert(mir_bgfx_raster_upload(owner, owner, 0, 1, 1, pixel, 4) == MIR_BGFX_OK);
    mir_bgfx_plan plan{};
    plan.generation = owner;
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = 1;
    plan.clip = {0, 0, 128, 64};
    constexpr mir_raster_quad q{0, {0,0,80,0,80,36,0,36}, {0,0,1,0,1,1,0,1}, 255};
    const mir_raster_quad draws[]{q, q, q};
    mir_bgfx_group groups[]{{0,1,127,3,0}, {1,2,128,4,0}};
    auto render = [&](int pair) {
        return mir_bgfx_composed_frame(owner, &plan, draws, 3, 0, groups, 2, pair);
    };
    assert(render(0) == MIR_BGFX_OK);
    assert(render(1) == MIR_BGFX_OK);
    groups[0].opacity = 130;
    assert(render(0) == MIR_BGFX_INVALID);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}
