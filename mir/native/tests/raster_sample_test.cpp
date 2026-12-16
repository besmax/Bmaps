/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster_sample.h>
#include <mir/bgfx_raster.h>

#include <cmath>
#include <cstdio>
#include <cstdlib>

#define CHECK(c) do { if (!(c)) { std::fprintf(stderr, "line %d %s\n", __LINE__, #c); std::abort(); } } while(false)

static unsigned uploads, frames;
static bool fail;
static uint64_t residentGeneration;

int mir_bgfx_raster_upload(uint64_t owner, uint64_t generation, uint32_t slot, uint32_t w, uint32_t h,
                           const uint8_t* pixels, size_t bytes) {
    CHECK(owner == 1 && generation > 0 && slot < 14);
    CHECK(w == (slot == 0 ? 98 : 66) && h == 66 && bytes == w * h * 4);
    for (size_t i = 0; i < bytes; ++i) CHECK(pixels[i] <= pixels[i | 3]);
    if (fail) return MIR_BGFX_RESOURCES;
    residentGeneration = generation;
    ++uploads;
    return MIR_BGFX_OK;
}

int mir_bgfx_raster_frame(uint64_t, const mir_bgfx_plan* plan, const mir_raster_quad* quads, size_t count) {
    if (residentGeneration != plan->generation) return MIR_BGFX_RESOURCES;
    CHECK(count == 14);
    for (size_t i = 0; i < count; ++i) {
        const auto& q = quads[i];
        CHECK(q.slot == i && q.opacity > 0 && q.uv[0] > 0 && q.uv[4] < 1);
        for (auto v : q.xy) CHECK(std::isfinite(v));
    }
    CHECK(quads[5].opacity == 128);
    CHECK(quads[5].opacity < 255 && quads[1].opacity == 255);
    CHECK(quads[1].xy[2] == quads[2].xy[0] && quads[1].xy[3] == quads[2].xy[1]);
    CHECK(quads[1].xy[4] == quads[4].xy[0] && quads[1].xy[5] == quads[4].xy[1]);
    CHECK(quads[12].xy[2] == quads[13].xy[0] && quads[12].xy[3] == quads[13].xy[1]);
    if (plan->camera.clockwise_degrees) CHECK(quads[1].xy[1] != quads[1].xy[3]);
    ++frames;
    return MIR_BGFX_OK;
}

int main() {
    mir_bgfx_plan p{};
    p.generation = 1;
    p.clip = {0, 0, 600, 800};
    p.camera.pixels_per_unit = 1;
    p.marker_x = 300;
    p.marker_y = 400;
    fail = true;
    CHECK(mir_raster_sample(1, &p) == MIR_BGFX_RESOURCES && frames == 0);
    fail = false;
    CHECK(mir_raster_sample(1, &p) == 0 && frames == 1 && uploads == 14);
    p.camera.pixels_per_unit = 1.125;
    p.camera.clockwise_degrees = 32;
    CHECK(mir_raster_sample(1, &p) == 0 && frames == 2 && uploads == 14);
    ++p.generation;
    CHECK(mir_raster_sample(1, &p) == 0 && frames == 3 && uploads == 28);
    for (unsigned i = 0; i < 10; ++i) {
        residentGeneration = ++p.generation;
        CHECK(mir_raster_sample(1, &p) == 0 && frames == 4 + i && uploads == 28);
    }
}
