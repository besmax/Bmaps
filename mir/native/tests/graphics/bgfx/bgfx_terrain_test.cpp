/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/graphics/bgfx/bgfx_plane.hpp"
#include <cassert>
#include <cmath>

int main() {
    uint64_t owner{};
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 800, 600, &owner) == MIR_BGFX_OK);
    mir_bgfx_plan plan{};
    plan.generation = owner;
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = 1;
    plan.clip = {0,0,800,600};
    constexpr uint8_t white[]{255,255,255,255};
    assert(mir_bgfx_raster_upload(owner,owner,0,1,1,white,4) == MIR_BGFX_OK);
    mir_raster_quad quad{0,{0,0,800,0,800,600,0,600},{0,0,1,0,1,1,0,1},255};
    int32_t packet[]{-5,1,45,800,600, 0,0,0,0,0,0,-1, 0,0x43480000,0,0,0,0,-1, 0,0,0x43480000,0x42000000,0,0,-1};
    auto submit = [&](size_t n) { return mir_bgfx_styled_frame(owner,&plan,&quad,1,0,packet,n,0); };
    assert(submit(26) == MIR_BGFX_OK);
    assert(submit(25) == MIR_BGFX_INVALID);
    packet[8] = 0x7fc00000;
    assert(submit(26) == MIR_BGFX_INVALID);
    packet[8] = 0;
    packet[12] = 1;
    assert(submit(26) == MIR_BGFX_INVALID);
    const auto view = *mir::Perspective::make(plan.camera,800,600,45);
    const auto matrix = view.clipTransform(false);
    assert(matrix[9] > .7 && matrix[11] < 0 && matrix[10] < 0);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}
