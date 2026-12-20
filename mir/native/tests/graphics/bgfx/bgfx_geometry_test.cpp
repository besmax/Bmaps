/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_raster.h>
#include "../../../src/graphics/bgfx/bgfx_geometry.hpp"
#include <cassert>
#include <mir/vector/vector.h>

using namespace mir::mvt;

void compareCoverage(const Feature& feature, const IndexedBatch& batch) {
    std::vector<float> paths;
    for (size_t i = 0; i < feature.starts.size(); ++i) {
        size_t end = i+1 == feature.starts.size() ? feature.points.size() : feature.starts[i+1];
        paths.insert(paths.end(), {-1, float(end-feature.starts[i])});
        for (auto j = feature.starts[i]; j < end; ++j) {
            paths.push_back(feature.points[j].x/16.f);
            paths.push_back(feature.points[j].y/16.f);
        }
    }
    const int32_t rules[]{0,0,0, 0,0xffffff,0};
    std::vector<uint8_t> image(512*512*4);
    assert(mir_vector_render(paths.data(), paths.size(), rules, 6, 1, 0, 0, image.data(), image.size()));
    for (int y = 0; y < 512; ++y) for (int x = 0; x < 512; ++x) {
        bool hit = false;
        for (size_t i = 0; i < batch.indices.size() && !hit; i += 3) {
            hit = true;
            for (size_t j = 0; j < 3; ++j) {
                auto a = batch.vertices.at(batch.indices[i+j]);
                auto b = batch.vertices.at(batch.indices[i+(j+1)%3]);
                if ((b.x-a.x)*((y+.5)/512-a.y) < (b.y-a.y)*((x+.5)/512-a.x)) hit = false;
            }
        }
        assert(image[(y*512+x)*4] == (hit ? 255 : 0));
    }
}

int main() {
    Feature shape{{}, Kind::polygon, {}, {{-2,0},{18,0},{18,16},{-2,16},
                                          {4,4},{4,12},{12,12},{12,4}}, {0,4}};
    const Paint fill{&shape, {128,64,32,128}};
    auto batch = indexedFills({&fill,1}, 16, {100,10000,100});
    assert(batch && batch->indices.size() > batch->vertices.size());
    double area = 0;
    for (size_t i = 0; i < batch->indices.size(); i += 3) {
        auto vertex = [&](size_t j) {
            auto v = batch->vertices.at(batch->indices[i+j]);
            assert(v.x >= 0 && v.x <= 1 && v.y >= 0 && v.y <= 1 && v.r == 64 && v.a == 128);
            return v;
        };
        auto a = vertex(0), b = vertex(1), c = vertex(2);
        area += std::abs((b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x)) / 2;
    }
    assert(area == .75);
    compareCoverage(shape, *batch);
    std::reverse(shape.points.begin()+4, shape.points.end());
    auto nested = indexedFills({&fill,1}, 16, {100,10000,100});
    assert(nested);
    compareCoverage(shape, *nested);
    std::reverse(shape.points.begin()+4, shape.points.end());
    assert(!indexedFills({&fill,1}, 16, {100,10000,1}));
    const Paint invalid[]{fill, {nullptr, {}}};
    assert(!indexedFills(invalid, 16, {100,10000,100}));
    uint64_t owner{};
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 128, 64, &owner) == MIR_BGFX_OK);
    mir::reference::Resources resources;
    assert(resources.initialize(mir::bgfx_shaders::Backend::Vulkan));
    {
        GeometryCache<IndexedBuffer> cache({4096,65536},65536,65536);
        GeometryKey key{{"water",1,0,0},1,1};
        assert(cache.store(key, decodeGeometry({}).tile, false));
        assert(cache.begin(1,1));
        auto upload = [&](const GeometryTile&) { return IndexedBuffer::create(*batch, resources.layout); };
        auto* buffer = cache.acquire(key, batch->bytes(), batch->bytes(), upload);
        assert(buffer);
        bgfx::setViewRect(0,0,0,128,64);
        assert(buffer->submit(0, resources, {0,0,64,0,0,64}, 128,64));
        assert(buffer->submit(0, resources, {128,0,0,64,-64,0}, 128,64));
        assert(!buffer->submit(0, resources, {}, 128,64));
        bgfx::frame();
        cache.complete(1,1);
    }
    resources.release();
    mir_bgfx_plan plan{};
    plan.generation = owner;
    plan.clip = {0,0,128,64};
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = 1;
    plan.camera.revision = 1;
    plan.camera.timestamp_nanos = 100;
    GeometryKey key{{"water",1,0,0},1,1};
    GeometrySubmission tiles[]{
        {key, {0,0,64,0,0,64}, decodeGeometry({}).tile, &*batch},
        {key, {64,0,64,0,0,64}, nullptr, nullptr}
    };
    assert(geometryFrame(owner, plan, tiles) == MIR_BGFX_OK);
    tiles[0].batch = nullptr;
    assert(geometryFrame(owner, plan, tiles) == MIR_BGFX_OK);
    plan.camera.revision++;
    tiles[1].key.revision++;
    assert(geometryFrame(owner, plan, tiles) == MIR_BGFX_LIMIT);
    plan.camera.revision--;
    tiles[1].key = key;
    assert(geometryFrame(owner, plan, tiles) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
    assert(geometryFrame(owner, plan, tiles) == MIR_BGFX_STALE);
    uint64_t next{};
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 128, 64, &next) == MIR_BGFX_OK);
    plan.generation = next;
    assert(geometryFrame(next, plan, tiles) == MIR_BGFX_LIMIT);
    tiles[0].tile = decodeGeometry({}).tile;
    tiles[0].batch = &*batch;
    assert(geometryFrame(next, plan, tiles) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(next) == MIR_BGFX_OK);
}
