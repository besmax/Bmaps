/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_raster.h>
#include <mir/samples/raster_sample.h>

#undef NDEBUG
#include <cassert>
#include <vector>

static std::vector<std::vector<uint8_t>> samples;
static unsigned frames;

int mir_bgfx_raster_upload(uint64_t owner, uint64_t generation, uint32_t slot, uint32_t w, uint32_t h,
                           const uint8_t* pixels, size_t bytes) {
    assert(owner && generation && slot == samples.size() && w == 96 && h == 64 && bytes == w*h*4);
    samples.emplace_back(pixels, pixels + bytes);
    return MIR_BGFX_OK;
}

int mir_bgfx_raster_frame(uint64_t, const mir_bgfx_plan*, const mir_raster_quad* quads, size_t count) {
    assert(count == 8);
    for (unsigned i = 0; i < count; ++i) {
        assert(quads[i].slot == i && quads[i].opacity == 255);
        if (i % 2) assert(quads[i-1].xy[2] < quads[i].xy[0]);
        if (i >= 2) assert(quads[i-2].xy[5] < quads[i].xy[1]);
    }
    ++frames;
    return MIR_BGFX_OK;
}

int main() {
    mir_bgfx_plan plan{};
    plan.generation = 1;
    plan.clip = {0, 0, 720, 1280};
    for (int i = 0; i < 2; ++i) assert(mir_raster_sample(1, &plan) == MIR_BGFX_OK);
    assert(frames == 2 && samples.size() == 8);
    for (unsigned i : {2, 4, 6, 7}) assert(samples[i] == samples[0]);
    assert(samples[1] != samples[3] && samples[3] != samples[5] && samples[5] != samples[7]);
    for (unsigned i = 3; i < samples[0].size(); i += 4) {
        for (const auto& image : samples) assert(image[i] == 255);
    }
}
