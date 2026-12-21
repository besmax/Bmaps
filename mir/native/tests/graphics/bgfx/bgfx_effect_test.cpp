/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_raster.h>
#include <cassert>
#include "../../../src/graphics/bgfx/bgfx_targets.hpp"

int main() {
    uint64_t owner{};
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 128, 64, &owner) == MIR_BGFX_OK);
    mir::raster::Targets targets;
    uint32_t used = 0;
    mir::raster::Targets::Entry first, second;
    assert(targets.acquire(12, 12, used, first) == MIR_BGFX_OK);
    assert(targets.acquire(24, 24, used, second) == MIR_BGFX_OK);
    assert(first.handle.idx != second.handle.idx);
    targets.trim(1);
    assert(targets.bytes == 2*64*64*4);
    bgfx::frame();
    targets.frameComplete();
    assert(targets.bytes == 64*64*4);
    targets.clear();
    constexpr uint8_t pixel[]{0, 40, 0, 100};
    assert(mir_bgfx_raster_upload(owner, owner, 0, 1, 1, pixel, 4) == MIR_BGFX_OK);
    mir_bgfx_plan plan{};
    plan.generation = owner;
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = 1;
    plan.clip = {0, 0, 128, 64};
    constexpr mir_raster_quad q{0, {0,0,80,0,80,36,0,36}, {0,0,1,0,1,1,0,1}, 255};
    const mir_raster_quad draws[]{q, q, q};
    int32_t words[]{1,3,200,1,1, -1,8,-1,2,-3};
    auto render = [&](int pair) {
        return mir_bgfx_styled_frame(owner, &plan, draws, 3, 0, words, 10, pair);
    };
    assert(render(0) == MIR_BGFX_OK);
    assert(render(1) == MIR_BGFX_OK);
    int32_t overflow[50]{};
    assert(mir_bgfx_styled_frame(owner, &plan, draws, 3, 0, overflow, 50, 0) == MIR_BGFX_LIMIT);
    assert(mir_bgfx_styled_frame(owner+1, &plan, draws, 3, 0, nullptr, 1, 0) ==
           mir_bgfx_composed_frame(owner+1, &plan, draws, 3, 0, nullptr, 1, 0));
    words[6] = 65;
    assert(render(0) == MIR_BGFX_INVALID);
    words[6] = 0;
    assert(render(0) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}
