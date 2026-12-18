/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/marker_quad.hpp>
#include <mir/samples/raster_sample.h>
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

static void composite() {
    SymbolLayer layer;
    const Symbol all[]{{2,1,{}, {}, {}}, {1,0,{}, {}, {}}};
    assert(layer.apply(all, {}, {}) == 2);
    const auto pointer = MarkerClip::make({-2,-1,2,10}, MarkerMask::Square, 0, MarkerAspect::Crop, {0,0,1,1,1,1}).value();
    const auto photo = MarkerClip::make({-10,-20,10,0}, MarkerMask::Circle, 0, MarkerAspect::Crop, {0,0,1,1,1,1}).value();
    const MarkerPart parts[]{{{7,1}, pointer}, {{8,2}, photo}};
    mir_camera_snapshot camera{MIR_CAMERA_SNAPSHOT_VERSION,0,1,0,{},1,0};
    auto frame = layer.sample({1,1}, 100, camera, {100,100}, [&](const auto&) {
        return std::span<const MarkerPart>(parts);
    });
    assert(frame && frame->items.size() == 4 && frame->clips.size() == 4);
    for (unsigned i=0; i<4; ++i) {
        assert(frame->items[i].symbol.id == 1 + i/2);
        assert(frame->items[i].symbol.artwork == parts[i%2].artwork);
    }
    SymbolHistory history(3);
    assert(history.attach(1) && history.submit(frame) && history.confirm(frame->key));
    assert(!history.pick(1,{41,31}).value().hit);
    assert(history.pick(1,{50,38}).value().hit == 2);
    assert(history.pick(1,{50,58}).value().hit == 2);
    assert(!history.pick(1,{55,58}).value().hit);
    assert(layer.animateFromInput(2, {{10,0},{}}, {}, 90, 100));
    auto next = layer.sample({1,2}, 150, camera, {100,100}, [&](const auto&) {
        return std::span<const MarkerPart>(parts);
    });
    assert(next && next->items[2].anchor.x == 55 && next->items[3].anchor.x == 55);
    assert(!layer.animateFromInput(2, {}, {}, -1, 100));
}

void visibleTopmost() {
    for (double scale : {1e-60, 3e-8, .5, 1e8, 1e200}) {
        SymbolLayer layer;
        const Symbol symbols[]{{1,0,{}, {}, {}}, {2,1,{}, {scale, 0, 1}, {}}};
        assert(layer.apply(symbols, {}, {}) == 2);
        auto frame = layer.sample({1,1}, 0, {MIR_CAMERA_SNAPSHOT_VERSION, 0, 1, 0, {}, 1, 0},
            {100,100}, [](const Symbol&) {
                return MarkerClip::make({-1,-1,1,1}, MarkerMask::Square, 0, MarkerAspect::Fit,
                                        {0,0,10,7,10,7}).value();
            });
        SymbolHistory history(1);
        assert(history.attach(1) && history.submit(frame) && history.confirm(frame->key));
        assert(history.pick(1,{50,50}).value().hit == (scale == .5 ? 2 : 1));
    }
}

int main() {
    visibleTopmost();
    composite();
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
