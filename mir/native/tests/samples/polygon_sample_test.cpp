/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/samples/polygon_sample.h>
#include <mir/graphics/bgfx/bgfx_raster.h>

#include <algorithm>
#include <array>
#include <cassert>
#include <cmath>
#include <vector>

namespace {
using Color = std::array<uint8_t, 4>;
using Frame = std::vector<mir_raster_quad>;
std::array<Color, 4> palette;
Frame submitted;
uint64_t currentOwner = 23;
mir_bgfx_plan plan{};
int uploads, frames, failSlot = -1, frameResult = MIR_BGFX_OK;

bool same(const Frame& a, const Frame& b) {
    return std::equal(a.begin(), a.end(), b.begin(), b.end(), [](const auto& x, const auto& y) {
        return x.slot == y.slot && x.opacity == y.opacity &&
            std::equal(x.xy, x.xy+8, y.xy) && std::equal(x.uv, x.uv+8, y.uv);
    });
}

double side(const mir_raster_quad& q, int i, double x, double y) {
    const int j = (i+2)%6;
    return (q.xy[j]-q.xy[i])*(y-q.xy[i+1]) - (q.xy[j+1]-q.xy[i+1])*(x-q.xy[i]);
}

// Probe the submitted float triangles independently of the mesh picker.
std::vector<uint32_t> layers(double x, double y) {
    const auto& c = plan.clip;
    x = c.x + x*c.width/100;
    y = c.y + y*c.height/100;
    std::vector<uint32_t> hits;
    for (const auto& q : submitted) {
        bool hit = true;
        for (int i : {0,2,4}) {
            double value = side(q,i,x,y);
            int j = (i+2)%6;
            if (value < 0 || (value == 0 && (q.xy[j+1] > q.xy[i+1] ||
                (q.xy[j+1] == q.xy[i+1] && q.xy[j] < q.xy[i])))) hit = false;
        }
        if (hit) hits.push_back(q.slot);
    }
    return hits;
}

void scene(double pan) {
    assert(mir_polygon_sample(currentOwner, &plan) == MIR_BGFX_OK);
    assert(!submitted.empty() && submitted.size() < 1024);
    const auto& c = plan.clip;
    uint32_t last = 4;
    for (const auto& q : submitted) {
        assert(q.slot == last || q.slot == last+1);
        last = q.slot;
        assert(q.slot <= 7 && q.opacity > 0 && q.opacity < 255);
        assert(q.xy[4] == q.xy[6] && q.xy[5] == q.xy[7]);
        assert(side(q,0,q.xy[4],q.xy[5]) > 0);
        for (int i : {0,2,4,6}) {
            assert(q.xy[i] >= c.x && q.xy[i] <= c.x + c.width);
            assert(q.xy[i+1] >= c.y && q.xy[i+1] <= c.y + c.height);
            assert(q.uv[i] == .5f && q.uv[i+1] == .5f);
        }
    }
    assert(last == 7);
    for (size_t i = 0; i < palette.size(); ++i) {
        assert(palette[i][3] == 255);
        for (size_t j = 0; j < i; ++j) assert(palette[i] != palette[j]);
    }
    using Layers = std::vector<uint32_t>;
    assert(layers(22.13+pan,48.37).empty());
    assert(layers(22.13+pan,24.37) == Layers{4});
    assert(layers(22.13+pan,13.87) == Layers{5});
    assert(layers(22.13+pan,32.13) == Layers{5});
    assert(layers(56.13+pan,55.37) == Layers({4,6}));
    assert(layers(44.13+pan,55.37) == Layers({4,6,7}));
    assert(layers(82.13+pan,55.37) == Layers{6});
    assert(layers(62.13+pan,84.37).empty());
    assert(layers(-.1,43.37).empty() && layers(100.1,52.37).empty());
    if (pan <= 0) assert(layers(.13,24.37) == Layers{4});
    if (pan >= 0) assert(layers(99.87,52.37) == Layers{6});
}

void invalidPlans() {
    assert(mir_polygon_sample(currentOwner, nullptr) == MIR_BGFX_INVALID);
    assert(mir_polygon_sample(0, &plan) == MIR_BGFX_INVALID);
    plan.clip = {20,10,600,800};
    assert(mir_polygon_sample(currentOwner, &plan) == MIR_BGFX_INVALID);
    plan.generation = 27;
    for (const auto& clip : std::array<mir_bgfx_clip,4>{{
             {-1,1,100,100}, {0,0,0,100}, {0,0,10,-1}, {INT32_MAX,0,1,1}}}) {
        plan.clip = clip;
        assert(mir_polygon_sample(currentOwner, &plan) == MIR_BGFX_INVALID);
    }
    plan.clip = {20,10,600,800};
    plan.camera.timestamp_nanos = -1;
    assert(mir_polygon_sample(currentOwner, &plan) == MIR_BGFX_INVALID);
    plan.camera.timestamp_nanos = 0;
    assert(!uploads && !frames);
}

void panAndRecovery() {
    failSlot = 6;
    assert(mir_polygon_sample(currentOwner, &plan) == MIR_BGFX_RESOURCES && frames == 0);
    failSlot = -1;
    uploads = 0;
    scene(0);
    assert(uploads == 4 && frames == 1);
    const Frame initial = submitted;
    ++plan.scene_revision;
    scene(0);
    assert(same(initial, submitted));
    plan.camera.timestamp_nanos = 2'000'000'000;
    scene(10);
    assert(!same(initial, submitted));
    plan.camera.timestamp_nanos = 6'000'000'000;
    scene(-10);
    plan.camera.timestamp_nanos = 8'000'000'000;
    scene(0);
    assert(same(initial, submitted) && uploads == 4 && frames == 5);
    frameResult = MIR_BGFX_STALE;
    assert(mir_polygon_sample(currentOwner, &plan) == MIR_BGFX_STALE);
    frameResult = MIR_BGFX_OK;
    ++plan.generation;
    plan.clip = {37,41,900,450};
    scene(0);
    assert(uploads == 8);
    ++currentOwner;
    scene(0);
    assert(uploads == 12);
    frameResult = MIR_BGFX_RESOURCES;
    assert(mir_polygon_sample(currentOwner, &plan) == MIR_BGFX_RESOURCES);
    palette = {};
    frameResult = MIR_BGFX_OK;
    assert(mir_polygon_sample(currentOwner, &plan) == MIR_BGFX_OK);
    assert(uploads == 16);
    for (const auto& color : palette) assert(color[3] == 255);
    for (int i = 1; i <= 80; ++i) {
        plan.camera.timestamp_nanos += 100'000'000;
        assert(mir_polygon_sample(currentOwner, &plan) == MIR_BGFX_OK);
    }
    assert(uploads == 16);
}
}

int mir_bgfx_raster_upload(uint64_t owner, uint64_t generation, uint32_t slot, uint32_t w, uint32_t h,
                           const uint8_t* pixels, size_t bytes) {
    assert(owner == currentOwner && generation == plan.generation);
    assert(slot >= 4 && slot <= 7 && w == 1 && h == 1 && bytes == 4 && pixels);
    if (int(slot) == failSlot) return MIR_BGFX_RESOURCES;
    std::copy_n(pixels, 4, palette[slot-4].begin());
    ++uploads;
    return MIR_BGFX_OK;
}

int mir_bgfx_raster_frame(uint64_t owner, const mir_bgfx_plan* p, const mir_raster_quad* quads, size_t count) {
    assert(owner == currentOwner && p == &plan && quads && count);
    ++frames;
    submitted.assign(quads, quads+count);
    return frameResult;
}

int main() {
    invalidPlans();
    panAndRecovery();
}
