/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/marker_quad.hpp>
#include <mir/raster_sample.h>
#undef NDEBUG
#include <cassert>
#include <cmath>

using namespace mir;
static unsigned uploads, frames;

int mir_bgfx_raster_upload(uint64_t owner, uint64_t generation, uint32_t slot, uint32_t w, uint32_t h,
                           const uint8_t* pixels, size_t bytes) {
    assert(owner && generation && slot == 0 && w == 98 && h == 66 && bytes == w*h*4);
    assert(pixels[0] == 255 && !pixels[1] && pixels[2] == 255 && pixels[3] == 255);
    ++uploads;
    return MIR_BGFX_OK;
}

int mir_bgfx_marker_frame(uint64_t, const mir_bgfx_plan*, const mir_marker_quad* q, size_t count) {
    assert(count == 6);
    for (unsigned i = 0; i < count; ++i) {
        assert(q[i].quad.slot == 0 && q[i].quad.opacity == 255);
        assert(std::abs(q[i].uv_min[0] - 1.5 / 98) < 1e-6);
        assert(std::abs(q[i].uv_max[1] - 64.5 / 66) < 1e-6);
        assert(q[i].half_width == q[i].half_height && q[i].scale > 0);
        if (i % 3 == 0) assert(q[i].radius == 0);
        if (i % 3 == 2) assert(q[i].radius == q[i].half_width);
        const double ratio = q[i].local[4] / q[i].local[5];
        assert(std::abs(ratio - (i < 3 ? 1. : 1.5)) < 1e-6);
    }
    ++frames;
    return MIR_BGFX_OK;
}

int main() {
    mir_bgfx_plan plan{};
    plan.generation = 1;
    plan.clip = {0, 0, 900, 600};
    plan.camera = {MIR_CAMERA_SNAPSHOT_VERSION, 0, 1, 0, {}, 1, 0};
    assert(mir_marker_sample(1, &plan, 2) == 0);
    plan.camera.timestamp_nanos = 500000000;
    plan.camera.revision++;
    plan.camera.clockwise_degrees = 32;
    assert(mir_marker_sample(1, &plan, 2) == 0 && uploads == 1 && frames == 2);

    SymbolLayer layer;
    const Symbol values[]{{1,0,{}, {}, {}}, {2,1,{}, {}, {}}};
    assert(layer.apply(values, {}, {}) == 2);
    SymbolHistory history(2);
    assert(history.attach(1));
    auto frame = layer.sample({1,1}, 500000000, plan.camera, {100,100}, [](const Symbol& s) {
        return MarkerClip::make({-20,-20,20,20}, s.id == 1 ? MarkerMask::Square : MarkerMask::Circle,
                                0, MarkerAspect::Crop, {1,1,96,64,98,66}).value();
    });
    assert(history.submit(frame) && history.confirm(frame->key));
    assert(history.pick(1,{31,31}).value().hit == 1);
    assert(history.pick(1,{50,50}).value().hit == 2);
    const auto quad = markerQuad(frame->items[1], frame->clips[1], 0);
    assert(quad.quad.xy[0] == 30 && quad.quad.xy[5] == 70);
    assert(std::abs(quad.quad.uv[0] - 17./98) < 1e-6);
    assert(std::abs(quad.quad.uv[1] - 1./66) < 1e-6);
}
