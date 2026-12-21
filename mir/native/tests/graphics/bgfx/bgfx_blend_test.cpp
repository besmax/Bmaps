/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_raster.h>
#include <cassert>
#include <cmath>
#include <initializer_list>

int main() {
    // Compare the two fixed-function passes to straight-color multiply on translucent pixels.
    for (double a : {0., .1, .5, 1.}) for (double b : {0., .25, .6, 1.}) {
        for (double s : {0., .4, 1.}) for (double d : {0., .3, 1.}) {
            const double src = a*s, dst = b*d;
            const double base = src*(1-b) + dst*(1-a);
            const double first = std::round((src*dst + dst*(1-a))*255)/255;
            assert(std::abs(first + src*(1-b) - (base + a*b*s*d)) <= .501/255);
            assert(std::abs(src + dst*(1-src) - (base + a*b*(s+d-s*d))) < 1e-10);
        }
    }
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
    mir_raster_quad draws[]{q, q, q};
    mir_bgfx_group groups[]{{0, 3, 255, 2, 1}, {0, 2, 128, 1, 0}};
    auto render = [&] { return mir_bgfx_composed_frame(owner, &plan, draws, 3, 0, groups, 2, 1); };
    assert(render() == MIR_BGFX_OK);
    draws[2].xy[0] = 5;
    assert(render() == MIR_BGFX_INVALID);
    draws[2] = q;
    groups[1].end = 3;
    assert(render() == MIR_BGFX_INVALID);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}
