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
    int32_t packet[68]{-5,1,45,800,600};
    for (int i = 0; i < 9; ++i) {
        auto p = packet+5+i*7;
        p[1] = i%3 == 1 ? 0x43480000 : 0;
        p[2] = i%3 == 2 ? 0x43480000 : 0;
        p[6] = i/3 == 1 ? 0x50000000 : -1;
    }
    auto submit = [&]() { return mir_bgfx_styled_frame(owner,&plan,&quad,1,0,packet,68,0); };
    assert(submit() == MIR_BGFX_OK);
    uint64_t stats[4]{};
    assert(mir_bgfx_indexed_stats(owner,owner,stats,4) == MIR_BGFX_OK);
    assert(stats[1] == 3);
    packet[11] = 0x50000000;
    assert(submit() == MIR_BGFX_INVALID);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}
