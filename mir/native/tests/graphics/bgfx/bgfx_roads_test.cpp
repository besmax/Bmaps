/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/graphics/bgfx/bgfx_roads.hpp"
#include <cassert>

using namespace mir::mvt;

int redAt(const IndexedBatch& batch, double x, double y) {
    int result = -1;
    for (size_t i = 0; i < batch.indices.size(); i += 3) {
        bool hit = true;
        for (size_t j = 0; j < 3; ++j) {
            auto a = batch.vertices.at(batch.indices[i+j]);
            auto b = batch.vertices.at(batch.indices[i+(j+1)%3]);
            assert(a.x >= 0 && a.x <= 1 && a.y >= 0 && a.y <= 1);
            if ((b.x-a.x)*(y-a.y) < (b.y-a.y)*(x-a.x)) hit = false;
        }
        if (hit) result = batch.vertices.at(batch.indices[i]).r;
    }
    return result;
}

int main() {
    Feature road{{}, Kind::line, {}, {{-16,32},{32,32},{32,32},{32,48}}, {0}};
    RoadPaint paints[]{{&road,{10,0,0,255},12}, {&road,{80,0,0,255},6}};
    MeshLimits limits{128,1000000,4096};
    for (double scale : {64.,128.,512.}) {
        auto batch = indexedRoads(paints, 64, scale, limits);
        assert(batch && !batch->indices.empty());
        assert(redAt(*batch, .001, .5) == 80);
        assert(redAt(*batch, .2, .5+2.9/scale) == 80);
        assert(redAt(*batch, .2, .5+3.1/scale) == 10);
        assert(redAt(*batch, .2, .5+6.1/scale) == -1);
        assert(redAt(*batch, .5+3/scale, .5-3/scale) == 10);
        assert(redAt(*batch, .5, .75+2/scale) == 80);
        assert(redAt(*batch, .5+5/scale, .75+5/scale) == -1);
    }
    auto prepared = indexedRoads(paints,64,128,limits);
    assert(prepared);
    uint64_t owner{};
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 128, 128, &owner) == MIR_BGFX_OK);
    mir_bgfx_plan plan{};
    plan.generation = owner;
    plan.clip = {0,0,128,128};
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = 1;
    plan.camera.revision = 1;
    plan.camera.timestamp_nanos = 100;
    GeometrySubmission tile{{{"roads", 0,0,0},1,128}, {128,0,0,128,-128,0},
                            decodeGeometry({}).tile, &*prepared};
    assert(geometryFrame(owner, plan, {&tile,1}) == MIR_BGFX_OK);
    tile.placement = {0,0,128,0,0,128};
    tile.batch = nullptr;
    assert(geometryFrame(owner, plan, {&tile,1}) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
    paints[1].rgba.a = 120;
    assert(!indexedRoads(paints,64,128,limits));
    paints[1].rgba.a = 255;
    assert(!indexedRoads(paints,64,0,limits));
    assert(!indexedRoads(paints,64,128,{128,1000000,2}));
    road.points = {{0,32},{64,32}};
    paints[0].width = 96;
    auto thick = indexedRoads(paints,64,64,limits);
    assert(thick && redAt(*thick,.5,.01) == 10 && redAt(*thick,.5,.99) == 10);
    road.points = {{1,1},{1,1}};
    assert(!indexedRoads(paints,64,128,limits));
}
