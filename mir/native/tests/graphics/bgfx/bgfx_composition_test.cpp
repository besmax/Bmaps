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
    constexpr mir_raster_quad q{0, {-2, .5, 80, .5, 80, 36, -2, 36}, {0,0,1,0,1,1,0,1}, 255};
    const mir_raster_quad draws[]{q, q, q};
    mir_bgfx_group groups[]{{0, 2, 128}, {1, 3, 255}};
    auto render = [&](int paired = 0) {
        return mir_bgfx_composed_frame(owner, &plan, draws, 3, 0, groups, 2, paired);
    };
    assert(render() == MIR_BGFX_INVALID);
    groups[0].end = 3;
    assert(render() == MIR_BGFX_OK);
    assert(render(1) == MIR_BGFX_OK);
    groups[1].end = 1;
    assert(render() == MIR_BGFX_OK);
    plan.clip = {100, 40, 20, 20};
    assert(render() == MIR_BGFX_OK);
    plan.clip = {0, 0, 128, 64};
    groups[1].end = 3;
    groups[1].opacity = 256;
    assert(render() == MIR_BGFX_INVALID);
    groups[1].opacity = 0;
    assert(render() == MIR_BGFX_OK);
    assert(mir_bgfx_composed_frame(owner, &plan, draws, 3, 0, groups, 99, 0) == MIR_BGFX_LIMIT);
    uint64_t next{};
    assert(mir_bgfx_resize(owner, owner, 96, 48, &next) == MIR_BGFX_OK);
    assert(render() != MIR_BGFX_OK);
    plan.generation = next;
    plan.clip = {0, 0, 96, 48};
    assert(render() == MIR_BGFX_RESOURCES);
    assert(mir_bgfx_raster_upload(owner, next, 0, 1, 1, pixel, 4) == MIR_BGFX_OK);
    assert(render() == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
    assert(render() != MIR_BGFX_OK);
}
