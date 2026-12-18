/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_coordinator.h>
#include <mir/graphics/bgfx/bgfx_raster.h>
#include "../../../src/graphics/bgfx_plan.hpp"
#include <bgfx/bgfx.h>

#include <array>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <thread>

#define CHECK(condition) do { if (!(condition)) { \
    std::fprintf(stderr, "%s:%d failed: %s\n", __FILE__, __LINE__, #condition); \
    std::exit(1); \
} } while (false)

namespace {

mir_bgfx_plan scene(uint64_t generation, uint32_t rgb = 0xffffff) {
    mir_bgfx_plan p{};
    p.generation = generation;
    p.scene_revision = 3;
    p.grid_rgb = rgb;
    p.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    p.camera.pixels_per_unit = 1;
    p.camera.revision = 8;
    p.camera.timestamp_nanos = 123;
    p.clip = {4, 6, 48, 32};
    p.marker_x = 25.25f;
    p.marker_y = 20;
    p.marker_radius = 10;
    return p;
}

bool near(float a, float b) {
    return std::abs(a - b) < 0.00001f;
}

void referenceScene() {
    using namespace mir::reference;
    auto p = scene(1, 0x123456);
    auto a = plan(p, 128, 64);
    CHECK(a.clip.x == 4 && a.clip.y == 6 && a.clip.width == 48 && a.clip.height == 32);
    CHECK(a.draws.size() == 3);
    const auto& grid = a.draws[0];
    CHECK(grid.texture == Texture::Grid && !grid.blend);
    CHECK(grid.r == 0x12 && grid.g == 0x34 && grid.b == 0x56 && grid.a == 255);
    CHECK(near(grid.left, 0) && near(grid.top, 0) && near(grid.right, 128) && near(grid.bottom, 64));
    // The repeating grid spans 64 world units. UV corners are TL, TR, BR and BL.
    CHECK(near(grid.uv[0].u, -1) && near(grid.uv[0].v, -0.5f));
    CHECK(near(grid.uv[2].u, 1) && near(grid.uv[2].v, 0.5f));
    const auto& overlay = a.draws[1];
    CHECK(overlay.texture == Texture::White && overlay.blend && overlay.a == 128);
    CHECK(overlay.left > 0 && overlay.right < 128 && overlay.left < overlay.right);
    CHECK(overlay.top > 0 && overlay.bottom < 64 && overlay.top < overlay.bottom);
    const auto& disk = a.draws[2];
    CHECK(disk.texture == Texture::Disc && disk.blend);
    CHECK(disk.r == 0 && disk.g == 255 && disk.b == 255 && disk.a == 255);
    CHECK(near(disk.left, 15.25f) && near(disk.right, 35.25f));
    CHECK(near(disk.top, 10) && near(disk.bottom, 30));

    p.camera.center = {INT64_MAX - 47, 0, 0, 0};
    p.camera.pixels_per_unit = 2;
    p.camera.clockwise_degrees = 90;
    p.marker_x = 64;
    p.marker_radius = 20;
    p.clip = {0, 0, 128, 64};
    auto b = plan(p, 128, 64);
    CHECK(near(b.draws[0].uv[0].u, 0) && near(b.draws[0].uv[0].v, 0.5f));
    CHECK(near(b.draws[0].uv[1].u, 0) && near(b.draws[0].uv[1].v, -0.5f));
    CHECK(near(b.draws[2].left, 44) && near(b.draws[2].right, 84));
    CHECK(b.clip.width == 128 && a.clip.width == 48);
    p.marker_radius = 0;
    CHECK(plan(p, 128, 64).draws[2].left == plan(p, 128, 64).draws[2].right);
}

void gpuMarkerBatch(bool strip, float radius, unsigned draws) {
    uint64_t owner = 0;
    CHECK(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 321, 160, &owner) == MIR_BGFX_OK);
    auto p = scene(owner);
    CHECK(p.gpu_marker == 0);
    p.clip = {0, 0, 321, 160};
    p.marker_y = 82.75f;
    p.marker_radius = radius;
    p.base_marker = 2;
    CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_INVALID);
    p.base_marker = 1;
    p.gpu_marker = 1;
    CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_INVALID);
    p.base_marker = 0;
    p.gpu_marker = 2;
    CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_INVALID);
    p.gpu_marker = 0;
    p.revision_patch = 2;
    CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_INVALID);
    p.revision_patch = strip;
    p.gpu_marker = 1;
    for (int i = 0; i < 2; ++i) {
        p.marker_x += 31.5f;
        ++p.camera.revision;
        CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_OK);
    }
    CHECK(bgfx::getStats()->numDrawCallsPeak == draws);
    CHECK(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

void ownership() {
    uint64_t owner = 42;
    int window;
    CHECK(mir_bgfx_stop(owner) != 0);
    CHECK(mir_bgfx_start(4, &window, 64, 64, &owner) == MIR_BGFX_INVALID);
    for (int type = 1; type <= 3; ++type)
        CHECK(mir_bgfx_start(type, nullptr, 64, 64, &owner) == MIR_BGFX_INVALID);
    CHECK(mir_bgfx_start(0, nullptr, 64, 64, nullptr) == MIR_BGFX_INVALID);
    CHECK(mir_bgfx_start(0, nullptr, -1, 64, &owner) == MIR_BGFX_INVALID);
    CHECK(mir_bgfx_start(0, nullptr, 64, 65536, &owner) != 0);
    CHECK(owner == 42);
    CHECK(mir_bgfx_start(0, nullptr, 128, 64, &owner) == 0 && owner != 0);
    CHECK(bgfx::getRendererType() == bgfx::RendererType::Noop);
    CHECK(!(bgfx::getCaps()->supported & BGFX_CAPS_RENDERER_MULTITHREADED));
    uint64_t other = 0;
    auto p = scene(owner);
    CHECK(mir_bgfx_start(0, &window, 64, 64, &other) == MIR_BGFX_BUSY);
    std::thread worker([&] {
        CHECK(mir_bgfx_start(0, &window, 64, 64, &other) == MIR_BGFX_BUSY);
        CHECK(mir_bgfx_add(owner, &window, 64, 64, &other) == MIR_BGFX_THREAD);
        CHECK(mir_bgfx_resize(owner, owner, 64, 64, &other) == MIR_BGFX_THREAD);
        CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_THREAD);
        CHECK(mir_bgfx_stop(owner) == MIR_BGFX_THREAD);
    });
    worker.join();
    CHECK(other == 0);
    CHECK(mir_bgfx_frame(owner, &p, 1) == 0);
    CHECK(mir_bgfx_frame(owner, &p, 1) == 0);
    CHECK(bgfx::getStats()->numDrawCallsPeak == 3);
    CHECK(mir_bgfx_stop(owner) == 0);
    CHECK(mir_bgfx_frame(owner, &p, 1) != 0);
    CHECK(mir_bgfx_start(0, nullptr, 64, 64, &other) == 0 && other != owner);
    CHECK(mir_bgfx_stop(owner) == MIR_BGFX_STALE);
    CHECK(mir_bgfx_frame(other, &p, 1) == MIR_BGFX_STALE);
    p = scene(other);
    CHECK(mir_bgfx_frame(other, &p, 1) == 0);
    CHECK(mir_bgfx_stop(other) == 0);
}

void limits() {
    uint64_t owner, out = 0;
    int windows[MIR_BGFX_MAX_WINDOWS]{};
    CHECK(mir_bgfx_start(0, nullptr, 64, 64, &owner) == 0);
    CHECK(mir_bgfx_frame(owner, nullptr, 1) == MIR_BGFX_INVALID);
    auto p = scene(owner);
    CHECK(mir_bgfx_frame(owner, &p, 0) != 0);
    CHECK(mir_bgfx_frame(owner, &p, SIZE_MAX) != 0);
    for (auto clip : {mir_bgfx_clip{-1, 0, 1, 1}, {0, 0, 0, 1}, {0, 0, 1, -1},
                      {1, 0, 64, 64}, {0, 63, 1, 2}, {INT32_MAX, 0, INT32_MAX, 1}}) {
        p.clip = clip;
        CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_INVALID);
    }
    p = scene(owner);
    p.marker_radius = -1;
    CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_INVALID);
    p.marker_radius = 10;
    p.marker_x = std::numeric_limits<float>::quiet_NaN();
    CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_INVALID);
    p = scene(owner);
    p.camera.pixels_per_unit = 0;
    CHECK(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_INVALID);
    p.camera.pixels_per_unit = std::numeric_limits<double>::denorm_min();
    CHECK(mir_bgfx_frame(owner, &p, 1) != 0);
    CHECK(mir_bgfx_add(owner, windows, 16385, 1, &out) == MIR_BGFX_LIMIT);
    std::array<mir_bgfx_plan, MIR_BGFX_MAX_WINDOWS> plans;
    plans[0] = scene(owner);
    for (size_t i = 1; i < plans.size(); ++i) {
        CHECK(mir_bgfx_add(owner, &windows[i], 64, 64, &out) == 0);
        plans[i] = scene(out);
    }
    CHECK(mir_bgfx_add(owner, windows, 64, 64, &out) == MIR_BGFX_LIMIT);
    CHECK(mir_bgfx_frame(owner, plans.data(), plans.size()) == 0);
    CHECK(mir_bgfx_frame(owner, plans.data(), plans.size()) == 0);
    CHECK(bgfx::getStats()->numDrawCallsPeak == 3 * plans.size());
    CHECK(mir_bgfx_stop(owner) == 0);
}

void windows() {
    int a, b, c;
    uint64_t owner, second, third, next = 0;
    CHECK(mir_bgfx_start(0, &a, 128, 64, &owner) == 0);
    CHECK(mir_bgfx_add(owner, &a, 64, 64, &next) == MIR_BGFX_INVALID);
    CHECK(mir_bgfx_add(owner, &b, 64, 64, &second) == 0 && second != owner);
    CHECK(mir_bgfx_add(owner, &b, 64, 64, &next) == MIR_BGFX_INVALID);
    CHECK(mir_bgfx_add(owner, &c, 96, 80, &third) == 0 && third != second);
    CHECK(mir_bgfx_remove(owner, owner) != 0);
    mir_bgfx_plan batch[] = {scene(third), scene(owner), scene(second, 0x112233)};
    batch[0].clip = {12, 0, 84, 80};
    batch[1].clip = {0, 0, 128, 64};
    batch[1].marker_radius = 0;
    batch[1].camera.revision = 100;
    CHECK(mir_bgfx_frame(owner, batch, 2) != 0);
    CHECK(mir_bgfx_frame(owner, batch, 3) == 0);
    CHECK(mir_bgfx_frame(owner, batch, 3) == 0);
    CHECK(bgfx::getStats()->numFrameBuffers == 2);
    CHECK(bgfx::getStats()->numDrawCallsPeak == 8);
    batch[0].scene_revision++;
    batch[2].camera.revision--;
    CHECK(mir_bgfx_frame(owner, batch, 3) == MIR_BGFX_STALE);
    batch[0].scene_revision--;
    batch[2].camera.revision++;
    CHECK(mir_bgfx_frame(owner, batch, 3) == 0);
    batch[2].scene_revision--;
    CHECK(mir_bgfx_frame(owner, batch, 3) == MIR_BGFX_STALE);
    batch[2].scene_revision++;
    batch[2].camera.timestamp_nanos--;
    CHECK(mir_bgfx_frame(owner, batch, 3) == MIR_BGFX_STALE);
    batch[2] = batch[0];
    CHECK(mir_bgfx_frame(owner, batch, 3) != 0);
    batch[2] = scene(second);
    CHECK(mir_bgfx_resize(owner, owner, 0, 64, &next) != 0 && next == 0);
    CHECK(mir_bgfx_resize(owner, owner, 256, 96, &next) == 0 && next != owner);
    CHECK(mir_bgfx_frame(owner, batch, 3) == MIR_BGFX_STALE);
    batch[1] = scene(next);
    CHECK(mir_bgfx_resize(owner, second, 96, 64, &next) == 0 && next != second);
    CHECK(mir_bgfx_frame(owner, batch, 3) == MIR_BGFX_STALE);
    batch[2] = scene(next);
    CHECK(mir_bgfx_frame(owner, batch, 3) == 0);
    CHECK(mir_bgfx_frame(owner, batch, 3) == 0);
    CHECK(bgfx::getStats()->width == 256 && bgfx::getStats()->height == 96);
    CHECK(mir_bgfx_remove(owner, next) == 0);
    CHECK(mir_bgfx_remove(owner, next) == MIR_BGFX_STALE);
    CHECK(mir_bgfx_frame(owner, batch, 2) == 0);
    CHECK(mir_bgfx_add(owner, &b, 64, 64, &second) == 0 && second != next);
    CHECK(mir_bgfx_frame(owner, batch, 3) == MIR_BGFX_STALE);
    batch[2] = scene(second);
    CHECK(mir_bgfx_frame(owner, batch, 3) == 0);
    CHECK(mir_bgfx_stop(owner) == 0);
}

struct ResourceCounts {
    uint16_t textures, frameBuffers, vertexBuffers, indexBuffers, dynamicVertexBuffers, dynamicIndexBuffers;
    bool operator==(const ResourceCounts&) const = default;
};

ResourceCounts activeResources() {
    const auto& stats = *bgfx::getStats();
    return {stats.numTextures, stats.numFrameBuffers, stats.numVertexBuffers, stats.numIndexBuffers,
            stats.numDynamicVertexBuffers, stats.numDynamicIndexBuffers};
}

void reportResources(const char* stage, const ResourceCounts& counts) {
    std::printf("  %s: textures=%hu framebuffers=%hu vertex=%hu index=%hu dynamicVertex=%hu dynamicIndex=%hu\n",
                stage, counts.textures, counts.frameBuffers, counts.vertexBuffers, counts.indexBuffers,
                counts.dynamicVertexBuffers, counts.dynamicIndexBuffers);
}

void sustainedLifecycle() {
    constexpr int cycles = 100;
    constexpr int repeatedFrames = 8;
    constexpr uint32_t tileCount = 8;
    constexpr uint8_t pixel[]{32, 64, 128, 255};
    constexpr mir_raster_quad tile{0, {0, 0, 16, 0, 16, 16, 0, 16}, {0, 0, 1, 0, 1, 1, 0, 1}, 255};
    std::array<mir_raster_quad, tileCount> tiles;
    for (uint32_t slot = 0; slot < tileCount; ++slot) {
        tiles[slot] = tile;
        tiles[slot].slot = slot;
    }

    int surfaces[4]{};
    uint64_t retiredOwner = 0;
    mir_bgfx_plan retiredPlan{};
    ResourceCounts baseline{}, resident{}, concurrent{};
    for (int cycle = 0; cycle < cycles; ++cycle) {
        auto* primary = &surfaces[cycle % 2];
        uint64_t owner = retiredOwner;
        CHECK(mir_bgfx_start(MIR_BGFX_NOOP, primary, 0, 80, &owner) == MIR_BGFX_INVALID);
        CHECK(owner == retiredOwner);
        CHECK(mir_bgfx_start(MIR_BGFX_NOOP, primary, 128, 80, &owner) == MIR_BGFX_OK);
        CHECK(owner > retiredOwner && owner > retiredPlan.generation);
        if (retiredOwner) {
            CHECK(mir_bgfx_stop(retiredOwner) == MIR_BGFX_STALE);
            CHECK(mir_bgfx_frame(owner, &retiredPlan, 1) == MIR_BGFX_STALE);
        }

        auto plan = scene(owner);
        CHECK(mir_bgfx_raster_frame(owner, &plan, tiles.data(), tiles.size()) == MIR_BGFX_RESOURCES);
        CHECK(mir_bgfx_raster_frame(owner, &plan, nullptr, 0) == MIR_BGFX_OK);
        if (cycle == 0) {
            baseline = activeResources();
            CHECK(baseline.textures > 0 && baseline.frameBuffers == 0);
            resident = baseline;
            resident.textures += tileCount;
            concurrent = resident;
            concurrent.frameBuffers += 2;
        }
        CHECK(activeResources() == baseline);

        for (uint32_t slot = 0; slot < tileCount; ++slot)
            CHECK(mir_bgfx_raster_upload(owner, owner, slot, 1, 1, pixel, sizeof pixel) == MIR_BGFX_OK);
        for (int frame = 0; frame < repeatedFrames; ++frame) {
            ++plan.camera.revision;
            CHECK(mir_bgfx_raster_frame(owner, &plan, tiles.data(), tiles.size()) == MIR_BGFX_OK);
            CHECK(activeResources() == resident);
        }

        uint64_t second = 0, third = 0;
        CHECK(mir_bgfx_add(owner, &surfaces[2], 64, 64, &second) == MIR_BGFX_OK);
        CHECK(mir_bgfx_add(owner, &surfaces[3], 96, 80, &third) == MIR_BGFX_OK);
        CHECK(mir_bgfx_raster_frame(owner, &plan, tiles.data(), tiles.size()) == MIR_BGFX_UNSUPPORTED);
        std::array batch{scene(third), plan, scene(second)};
        for (int frame = 0; frame < repeatedFrames; ++frame) {
            ++batch[0].camera.revision;
            ++batch[1].scene_revision;
            CHECK(mir_bgfx_frame(owner, batch.data(), batch.size()) == MIR_BGFX_OK);
            CHECK(activeResources() == concurrent);
        }

        uint64_t resizedSecond = 0, resizedPrimary = 0;
        CHECK(mir_bgfx_resize(owner, second, 0, 64, &resizedSecond) == MIR_BGFX_INVALID);
        CHECK(resizedSecond == 0);
        CHECK(mir_bgfx_resize(owner, second, 104, 80, &resizedSecond) == MIR_BGFX_OK);
        ++batch[0].scene_revision;
        CHECK(mir_bgfx_frame(owner, batch.data(), batch.size()) == MIR_BGFX_STALE);
        --batch[0].scene_revision;
        batch[2] = scene(resizedSecond);
        CHECK(mir_bgfx_frame(owner, batch.data(), batch.size()) == MIR_BGFX_OK);
        CHECK(activeResources() == concurrent);

        CHECK(mir_bgfx_resize(owner, owner, 160 + cycle, 96, &resizedPrimary) == MIR_BGFX_OK);
        CHECK(mir_bgfx_frame(owner, batch.data(), batch.size()) == MIR_BGFX_STALE);
        batch[1] = scene(resizedPrimary);
        auto resized = baseline;
        resized.frameBuffers += 2;
        for (int frame = 0; frame < repeatedFrames; ++frame) {
            ++batch[2].camera.revision;
            CHECK(mir_bgfx_frame(owner, batch.data(), batch.size()) == MIR_BGFX_OK);
            CHECK(activeResources() == resized);
        }
        CHECK(bgfx::getStats()->width == 160 + cycle && bgfx::getStats()->height == 96);

        CHECK(mir_bgfx_remove(owner, second) == MIR_BGFX_STALE);
        CHECK(mir_bgfx_remove(owner, resizedSecond) == MIR_BGFX_OK);
        CHECK(mir_bgfx_frame(owner, batch.data(), batch.size()) == MIR_BGFX_STALE);
        CHECK(mir_bgfx_frame(owner, batch.data(), 2) == MIR_BGFX_OK);
        --resized.frameBuffers;
        CHECK(activeResources() == resized);
        CHECK(mir_bgfx_remove(owner, third) == MIR_BGFX_OK);
        plan = batch[1];
        CHECK(mir_bgfx_raster_frame(owner, &plan, tiles.data(), tiles.size()) == MIR_BGFX_RESOURCES);
        for (uint32_t slot = 0; slot < tileCount; ++slot)
            CHECK(mir_bgfx_raster_upload(owner, resizedPrimary, slot, 1, 1, pixel, sizeof pixel) == MIR_BGFX_OK);
        CHECK(mir_bgfx_raster_frame(owner, &plan, tiles.data(), tiles.size()) == MIR_BGFX_OK);
        CHECK(activeResources() == resident);
        CHECK(mir_bgfx_raster_release(owner, resizedPrimary, tileCount - 1) == MIR_BGFX_OK);
        CHECK(mir_bgfx_raster_frame(owner, &plan, tiles.data(), tiles.size()) == MIR_BGFX_RESOURCES);
        for (int frame = 0; frame < repeatedFrames; ++frame)
            CHECK(mir_bgfx_raster_frame(owner, &plan, tiles.data(), tiles.size() - 1) == MIR_BGFX_OK);
        auto released = resident;
        --released.textures;
        CHECK(activeResources() == released);
        CHECK(mir_bgfx_stop(owner) == MIR_BGFX_OK);
        CHECK(mir_bgfx_frame(owner, &plan, 1) == MIR_BGFX_STALE);
        retiredOwner = owner;
        retiredPlan = plan;
    }
    std::printf("bgfx Noop lifecycle: %d cycles\n", cycles);
    reportResources("reopen baseline", baseline);
    reportResources("raster resident", resident);
    reportResources("three surfaces", concurrent);
}

} // namespace

int main() {
    referenceScene();
    gpuMarkerBatch(true, 10, 5);
    gpuMarkerBatch(false, 10, 4);
    gpuMarkerBatch(true, 0, 3);
    ownership();
    limits();
    windows();
    sustainedLifecycle();
}
