/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_raster.h>
#include <mir/graphics/bgfx/marker_quad.hpp>
#include <mir/vector/vector.h>
#include "../../../src/graphics/bgfx/bgfx_raster.hpp"

#include <cassert>
#include <limits>
#include <thread>
#include <vector>

namespace {

constexpr uint8_t pixel[]{96, 48, 0, 128};
constexpr mir_raster_quad tile{31, {0, 8, 96, 0, 128, 48, 32, 64},
                               {0, .25f, .75f, .25f, .75f, 1, 0, 1}, 103};

void geometryAndBlend() {
    const auto vertices = mir::raster::vertices(tile, 128, 64);
    constexpr float expected[][4] = {
        {-1, .75f, 0, .25f}, {.5f, 1, .75f, .25f}, {1, -.5f, .75f, 1},
        {-1, .75f, 0, .25f}, {1, -.5f, .75f, 1}, {-.5f, -1, 0, 1}
    };
    assert(vertices.size() == 6);
    for (size_t i = 0; i < 6; ++i) {
        const auto& v = vertices[i];
        assert(v.x == expected[i][0] && v.y == expected[i][1] && v.z == 0);
        assert(v.scale == 0);
        assert(v.u == expected[i][2] && v.v == expected[i][3]);
        assert(v.r == 103 && v.g == 103 && v.b == 103 && v.a == 103);
    }
    assert(mir::raster::samplerFlags == (BGFX_SAMPLER_U_CLAMP | BGFX_SAMPLER_V_CLAMP));
    assert(mir::raster::drawState == (BGFX_STATE_WRITE_RGB | BGFX_STATE_WRITE_A |
           BGFX_STATE_BLEND_FUNC(BGFX_STATE_BLEND_ONE, BGFX_STATE_BLEND_INV_SRC_ALPHA)));
}

uint64_t start() {
    uint64_t owner = 0;
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 128, 64, &owner) == MIR_BGFX_OK);
    return owner;
}

mir_bgfx_plan scene(uint64_t generation) {
    mir_bgfx_plan p{};
    p.generation = generation;
    p.scene_revision = 5;
    p.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    p.camera.pixels_per_unit = 1;
    p.camera.revision = 8;
    p.camera.timestamp_nanos = 100;
    p.clip = {4, 8, 100, 54};
    return p;
}

int upload(uint64_t owner, uint64_t generation, uint32_t slot = 31) {
    return mir_bgfx_raster_upload(owner, generation, slot, 1, 1, pixel, sizeof pixel);
}

constexpr mir_marker_quad photo{tile, {-8, -6, 8, -6, 8, 6, -8, 6},
                                8, 6, 3, 2, {.125f, .25f}, {.875f, .75f}};

void markerVertices() {
    const auto vertices = mir::raster::vertices(photo, 128, 64);
    constexpr size_t corners[]{0, 1, 2, 0, 2, 3};
    for (size_t i = 0; i < vertices.size(); ++i) {
        const auto& v = vertices[i];
        const auto j = corners[i] * 2;
        assert(v.localX == photo.local[j] && v.localY == photo.local[j + 1]);
        assert(v.u == tile.uv[j] && v.v == tile.uv[j + 1]);
        assert(v.halfWidth == 8 && v.halfHeight == 6 && v.radius == 3 && v.scale == 2);
        assert(v.minU == .125f && v.minV == .25f && v.maxU == .875f && v.maxV == .75f);
    }
}

void markerAntialiasing() {
    static_assert(sizeof(mir::reference::Vertex) == 64);
    constexpr mir_marker_quad fit{
        {31, {72, 16, 72, 48, 56, 48, 56, 16},
             {.25f, .375f, .75f, .375f, .75f, .625f, .25f, .625f}, 103},
        {-8, -4, 8, -4, 8, 4, -8, 4}, 8, 8, 6, 2, {.26f, .385f}, {.74f, .615f}
    };
    auto crop = fit;
    crop.half_height = 4;
    crop.radius = 0;
    crop.uv_min[1] = .25f;
    crop.uv_max[1] = .75f;
    for (const auto& marker : {fit, crop}) {
        const auto expanded = mir::raster::submissionQuad(marker);
        const auto vertices = mir::raster::vertices(expanded, 128, 64);
        constexpr size_t corners[]{0, 1, 2, 0, 2, 3};
        for (size_t i = 0; i < vertices.size(); ++i) {
            const auto& v = vertices[i];
            const auto j = corners[i] * 2;
            const int dx = marker.local[j] < 0 ? -1 : 1;
            const int dy = marker.local[j + 1] < 0 ? -1 : 1;
            // A quarter turn maps local +X to screen +Y and local +Y to screen -X.
            assert((1 + v.x) * 64 == marker.quad.xy[j] - dy);
            assert((1 - v.y) * 32 == marker.quad.xy[j + 1] + dx);
            assert(v.localX == dx * 8.f && v.localY == dy * 4.f);
            assert(std::abs(v.localX) + 1 / v.scale == 8.5f);
            assert(std::abs(v.localY) + 1 / v.scale == 4.5f);
            assert(v.halfWidth == 8 && v.halfHeight == marker.half_height && v.radius == marker.radius);
            assert(v.u == marker.quad.uv[j] + dx / 64.f);
            assert(v.v == marker.quad.uv[j + 1] + dy / 64.f);
            assert(v.minU == marker.uv_min[0] && v.minV == marker.uv_min[1]);
            assert(v.maxU == marker.uv_max[0] && v.maxV == marker.uv_max[1]);
            assert(v.a == 103);
        }
    }
}

mir_marker_quad scaledMarker(double scale, uint32_t slot) {
    const auto clip = mir::MarkerClip::make({-1, -1, 1, 1}, mir::MarkerMask::Rounded, .5,
                                             mir::MarkerAspect::Fit, {0, 0, 10, 7, 10, 7}).value();
    mir::PlacedSymbol placed{{}, clip.maskBox, {64, 32}, 1, 0};
    placed.symbol.pose.scale = scale;
    return mir::markerQuad(placed, clip, slot);
}

void markerScaleTransitions() {
    const auto owner = start();
    auto p = scene(owner);
    assert(upload(owner, owner, 0) == MIR_BGFX_OK);
    assert(upload(owner, owner) == MIR_BGFX_OK);
    const auto early = scaledMarker(3e-8, 0);
    const auto underflow = scaledMarker(1e-60, 0);
    assert(early.scale > 0 && underflow.scale == 0);
    const auto visible = scaledMarker(1, 31);
    const mir_marker_quad mixed[]{early, visible, underflow, scaledMarker(.5, 31), visible, early};
    for (int i = 0; i < 4; ++i)
        assert(mir_bgfx_marker_frame(owner, &p, mixed, std::size(mixed)) == MIR_BGFX_OK);
    assert(bgfx::getStats()->numDrawCallsPeak == 1);
    assert(bgfx::getStats()->transientVbUsed == 18 * sizeof(mir::reference::Vertex));

    auto next = p;
    ++next.scene_revision;
    const mir_marker_quad hidden[]{early, underflow, scaledMarker(std::numeric_limits<float>::denorm_min(), 0),
                                   scaledMarker(1e8, 0)};
    for (int i = 0; i < 4; ++i)
        assert(mir_bgfx_marker_frame(owner, &next, hidden, std::size(hidden)) == MIR_BGFX_OK);
    assert(bgfx::getStats()->transientVbUsed == 0);
    assert(mir_bgfx_marker_frame(owner, &p, &visible, 1) == MIR_BGFX_STALE);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

void markerImagePrecision() {
    const auto marker = scaledMarker(0x1p-23, 31);
    const float half = marker.local[5];
    const float padding = 1.f / marker.scale;
    assert(half == .7f && (half + padding) - padding == 1.f);
    const auto expanded = mir::raster::submissionQuad(marker);
    for (const auto& v : mir::raster::vertices(expanded, 128, 64)) {
        assert(std::abs(v.localY) == half && std::abs(v.localX) == 1);
        assert(v.halfWidth == 1 && v.halfHeight == 1 && v.radius == .5f);
    }
}

void markerBatches() {
    const auto owner = start();
    auto p = scene(owner);
    assert(mir_bgfx_marker_frame(owner, &p, nullptr, 0) == MIR_BGFX_OK);
    assert(mir_bgfx_marker_frame(owner, &p, nullptr, 1) == MIR_BGFX_INVALID);
    assert(mir_bgfx_marker_frame(owner, &p, &photo, SIZE_MAX) == MIR_BGFX_LIMIT);
    assert(mir_bgfx_marker_frame(owner, &p, &photo, 1) == MIR_BGFX_RESOURCES);
    assert(upload(owner, owner) == MIR_BGFX_OK);
    assert(upload(owner, owner, 0) == MIR_BGFX_OK);
    auto future = p;
    ++future.scene_revision;
    for (int field = 0; field < 9; ++field) {
        auto q = photo;
        if (field == 0) q.scale = -1;
        if (field == 1) q.local[7] = std::numeric_limits<float>::quiet_NaN();
        if (field == 2) q.uv_min[0] = 1;
        if (field == 3) q.radius = -1;
        if (field == 4) q.scale = std::numeric_limits<float>::infinity();
        if (field == 5) q.local[2] = q.local[4] = q.local[0] = q.local[6] = 0;
        if (field == 6) q.local[5] = 5;
        if (field == 7) q.quad.xy[0] = std::numeric_limits<float>::max() / 2;
        if (field == 8) q.quad.uv[0] = std::numeric_limits<float>::max();
        assert(mir_bgfx_marker_frame(owner, &future, &q, 1) == MIR_BGFX_INVALID);
    }
    std::vector<mir_marker_quad> batch(10000, photo);
    batch[5000].quad.slot = 0;
    batch.back().radius = 0;
    for (int i = 0; i < 2; ++i)
        assert(mir_bgfx_marker_frame(owner, &p, batch.data(), batch.size()) == MIR_BGFX_OK);
    assert(bgfx::getStats()->numDrawCallsPeak == 3);
    assert(mir_bgfx_raster_release(owner, owner, 31) == MIR_BGFX_OK);
    assert(mir_bgfx_marker_frame(owner, &future, batch.data(), batch.size()) == MIR_BGFX_RESOURCES);
    assert(mir_bgfx_raster_frame(owner, &p, nullptr, 0) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

void submissions() {
    const auto owner = start();
    auto p = scene(owner);
    assert(mir_bgfx_raster_frame(owner, &p, nullptr, 0) == MIR_BGFX_OK);
    const auto initialTextures = bgfx::getStats()->numTextures;
    assert(upload(owner, owner, 0) == MIR_BGFX_OK);
    assert(upload(owner, owner) == MIR_BGFX_OK);
    assert(upload(owner, owner) == MIR_BGFX_OK);
    mir_raster_quad batch[]{tile, tile, tile};
    batch[0].slot = 0;
    batch[0].opacity = 255;
    batch[2].slot = 1;
    auto future = p;
    ++future.scene_revision;
    assert(mir_bgfx_raster_frame(owner, &future, batch, 3) == MIR_BGFX_RESOURCES);
    for (int i = 0; i < 2; ++i)
        assert(mir_bgfx_raster_frame(owner, &p, batch, 2) == MIR_BGFX_OK);
    assert(bgfx::getStats()->numDrawCallsPeak == 2);
    assert(bgfx::getStats()->numTextures == initialTextures + 2);

    constexpr uint8_t pair[]{0, 0, 0, 0, 0, 0, 255, 255};
    assert(mir_bgfx_raster_upload(owner, owner, 31, 2, 1, pair, sizeof pair) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_OK);
    assert(bgfx::getStats()->numTextures == initialTextures + 2);

    auto older = p;
    --older.scene_revision;
    assert(mir_bgfx_raster_frame(owner, &older, &tile, 1) == MIR_BGFX_STALE);
    older = p;
    --older.camera.revision;
    assert(mir_bgfx_raster_frame(owner, &older, &tile, 1) == MIR_BGFX_STALE);
    older = p;
    --older.camera.timestamp_nanos;
    assert(mir_bgfx_raster_frame(owner, &older, &tile, 1) == MIR_BGFX_STALE);
    assert(mir_bgfx_frame(owner, &older, 1) == MIR_BGFX_STALE);
    assert(mir_bgfx_frame(owner, &future, 1) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_STALE);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

void invalidInputs() {
    const auto owner = start();
    auto p = scene(owner);
    assert(mir_bgfx_raster_upload(owner, owner, 31, 1, 1, nullptr, 4) == MIR_BGFX_INVALID);
    assert(mir_bgfx_raster_upload(owner, owner, 31, 1, 0, pixel, 0) == MIR_BGFX_INVALID);
    assert(mir_bgfx_raster_upload(owner, owner, 31, 1, 1, pixel, 3) == MIR_BGFX_INVALID);
    assert(mir_bgfx_raster_upload(owner, owner, 31, 1, 1, pixel, SIZE_MAX) == MIR_BGFX_INVALID);
    assert(mir_bgfx_raster_upload(owner, owner, 31, UINT32_MAX, UINT32_MAX, pixel, 4) == MIR_BGFX_LIMIT);
    assert(upload(owner, owner, 64) == MIR_BGFX_LIMIT);
    assert(upload(owner, owner) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_frame(owner, nullptr, &tile, 1) == MIR_BGFX_INVALID);
    assert(mir_bgfx_raster_frame(owner, &p, nullptr, 1) == MIR_BGFX_INVALID);
    assert(mir_bgfx_raster_frame(owner, &p, &tile, SIZE_MAX) == MIR_BGFX_LIMIT);
    auto q = tile;
    q.slot = UINT32_MAX;
    assert(mir_bgfx_raster_frame(owner, &p, &q, 1) == MIR_BGFX_LIMIT);
    q = tile;
    q.xy[7] = std::numeric_limits<float>::quiet_NaN();
    assert(mir_bgfx_raster_frame(owner, &p, &q, 1) == MIR_BGFX_INVALID);
    q = tile;
    q.uv[5] = std::numeric_limits<float>::infinity();
    assert(mir_bgfx_raster_frame(owner, &p, &q, 1) == MIR_BGFX_INVALID);
    p.clip.height = 57;
    assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_INVALID);
    p = scene(owner);
    p.camera.pixels_per_unit = 0;
    assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_INVALID);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

void ownershipAndLoss() {
    const auto owner = start();
    auto p = scene(owner);
    std::thread worker([&] {
        assert(upload(owner, owner) == MIR_BGFX_THREAD);
        assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_THREAD);
    });
    worker.join();
    int window;
    uint64_t other;
    assert(mir_bgfx_add(owner, &window, 64, 64, &other) == MIR_BGFX_OK);
    assert(upload(owner, owner) != MIR_BGFX_OK);
    assert(upload(owner, other) != MIR_BGFX_OK);
    assert(mir_bgfx_raster_frame(owner, &p, nullptr, 0) != MIR_BGFX_OK);
    assert(mir_bgfx_remove(owner, other) == MIR_BGFX_OK);
    assert(upload(owner, owner) == MIR_BGFX_OK);
    uint64_t next;
    assert(mir_bgfx_resize(owner, owner, 129, 64, &next) == MIR_BGFX_OK);
    assert(upload(owner, owner) == MIR_BGFX_STALE);
    assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_STALE);
    p.generation = next;
    assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_RESOURCES);
    assert(upload(owner, next) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_OK);
    assert(upload(owner, next) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
    const auto fresh = start();
    assert(upload(owner, next) == MIR_BGFX_STALE);
    assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_STALE);
    p.generation = fresh;
    assert(mir_bgfx_raster_frame(fresh, &p, &tile, 1) == MIR_BGFX_RESOURCES);
    assert(mir_bgfx_stop(fresh) == MIR_BGFX_OK);
}

void atlasSampling() {
    const auto owner = start();
    auto p = scene(owner);
    auto page = tile;
    page.slot = 63;
    constexpr uint64_t mask = uint64_t{1} << 63;
    assert(upload(owner, owner, 63) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_atlas_frame(owner, &p, &page, 1, mask) == MIR_BGFX_INVALID);
    assert(mir_bgfx_raster_frame(owner, &p, &page, 1) == MIR_BGFX_OK);
    const std::array<uint8_t, 4 * 8 * 4> pixels{};
    assert(mir_bgfx_raster_upload(owner, owner, 63, 4, 8, pixels.data(), pixels.size()) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_atlas_frame(owner, &p, &page, 1, mask) == MIR_BGFX_OK);
    const auto vertices = mir::raster::vertices(page, 1920, 3000, 4, 8);
    for (const auto& v : vertices) {
        assert(v.scale < 0 && v.minU == .125f && v.minV == .0625f);
        assert(v.a == tile.opacity);
    }
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

constexpr mir_raster_quad rotated{31, {72, 16, 72, 48, 40, 48, 40, 16},
                                   {0, 0, 1, 0, 1, 1, 0, 1}, 255};

std::vector<uint8_t> indexedTile(uint16_t vertices = 4) {
    const int32_t rules[]{0x603000, 0, 0};
    std::vector<uint8_t> data(68);
    assert(mir_vector_indexed(nullptr, 0, rules, 3, 1, 0, 0, data.data(), data.size()) == 68);
    if (vertices > 4) {
        data[0] = uint8_t(vertices);
        data[1] = uint8_t(vertices >> 8);
        data.insert(data.end() - 12, size_t(vertices - 4) * 12, 0);
    }
    return data;
}

void checkStats(uint64_t owner, std::array<uint64_t, 4> expected) {
    std::array<uint64_t, 4> stats{};
    assert(mir_bgfx_indexed_stats(owner, owner, stats.data(), stats.size()) == MIR_BGFX_OK);
    assert(stats == expected);
}

void mixedTiles() {
    const auto owner = start();
    const auto plan = scene(owner);
    const auto data = indexedTile();
    constexpr size_t bytes = 4 * sizeof(mir::reference::Vertex) + 12;
    const std::array<uint8_t, 16> page{};
    assert(mir_bgfx_raster_upload(owner, owner, 31, 2, 2, page.data(), page.size()) == MIR_BGFX_OK);
    assert(mir_bgfx_indexed_upload(owner, owner, 31, data.data(), data.size()) == MIR_BGFX_OK);
    checkStats(owner, {0, 0, bytes, 0});
    auto faded = rotated, cropped = rotated, warped = rotated, collapsed = rotated;
    faded.opacity = 254;
    cropped.uv[0] = .00001f;
    warped.xy[4] += 1;
    collapsed.xy[2] = collapsed.xy[4] = collapsed.xy[0];
    collapsed.xy[3] = collapsed.xy[5] = collapsed.xy[1];
    collapsed.xy[6] = collapsed.xy[0];
    const mir_raster_quad mixed[]{faded, cropped, rotated, warped, collapsed, rotated, cropped};
    auto frame = [&](uint64_t mask) {
        assert(mir_bgfx_raster_atlas_frame(owner, &plan, mixed, std::size(mixed), mask) == MIR_BGFX_OK);
    };
    frame(0);
    checkStats(owner, {2, 3, bytes, bytes});
    assert(mir_bgfx_raster_atlas_frame(owner, &plan, nullptr, 1, 0) == MIR_BGFX_INVALID);
    checkStats(owner, {2, 3, bytes, bytes});
    frame(0);
    checkStats(owner, {2, 3, bytes, 0});
    assert(bgfx::getStats()->numDrawCallsPeak == 5);
    assert(bgfx::getStats()->transientVbUsed == 30 * sizeof(mir::reference::Vertex));
    frame(uint64_t{1} << 31);
    checkStats(owner, {0, 1, bytes, 0});
    assert(mir_bgfx_raster_frame(owner, &plan, &rotated, 1) == MIR_BGFX_OK);
    checkStats(owner, {0, 1, bytes, 0});
    assert(mir_bgfx_raster_atlas_frame(owner, &plan, &rotated, 1, 0) == MIR_BGFX_OK);
    checkStats(owner, {1, 0, bytes, 0});
    assert(mir_bgfx_raster_upload(owner, owner, 31, 2, 2, page.data(), page.size()) == MIR_BGFX_OK);
    frame(0);
    checkStats(owner, {0, 1, 0, 0});
    assert(upload(owner, owner) == MIR_BGFX_OK);
    assert(mir_bgfx_indexed_upload(owner, owner, 31, data.data(), data.size()) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_release(owner, owner, 31) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_atlas_frame(owner, &plan, &rotated, 1, 0) == MIR_BGFX_RESOURCES);
    assert(upload(owner, owner) == MIR_BGFX_OK);
    frame(0);
    checkStats(owner, {0, 1, 0, bytes});
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

void pairedTiles() {
    const auto owner = start();
    auto plan = scene(owner);
    plan.clip = {0, 0, 128, 64};
    const auto data = indexedTile();
    constexpr size_t bytes = 4 * sizeof(mir::reference::Vertex) + 12;
    assert(upload(owner, owner) == MIR_BGFX_OK);
    assert(mir_bgfx_indexed_upload(owner, owner, 31, data.data(), data.size()) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_pair(owner, &plan, &rotated, 1, 0) == MIR_BGFX_OK);
    checkStats(owner, {1, 1, bytes, bytes});
    assert(mir_bgfx_raster_pair(owner, &plan, &tile, 1, 0) == MIR_BGFX_OK);
    checkStats(owner, {0, 2, bytes, 0});
    plan.clip.width--;
    assert(mir_bgfx_raster_pair(owner, &plan, &tile, 1, 0) == MIR_BGFX_INVALID);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

void splitTiles() {
    const auto owner = start();
    auto plan = scene(owner);
    const auto data = indexedTile();
    constexpr size_t bytes = 4 * sizeof(mir::reference::Vertex) + 12;
    assert(upload(owner, owner) == MIR_BGFX_OK);
    assert(mir_bgfx_indexed_upload(owner, owner, 31, data.data(), data.size()) == MIR_BGFX_OK);
    assert(mir_bgfx_indexed_split(owner, owner + 1, 1) == MIR_BGFX_STALE);
    assert(mir_bgfx_indexed_split(owner, owner, 1) == MIR_BGFX_OK);
    assert(mir_bgfx_indexed_split(owner, owner, 2) == MIR_BGFX_INVALID);
    auto left = rotated;
    for (size_t i = 0; i < 8; i += 2) left.xy[i] -= 8;
    const mir_raster_quad layers[]{rotated, rotated, tile, left};
    auto frame = [&] {
        assert(mir_bgfx_raster_atlas_frame(owner, &plan, layers, std::size(layers), 0) == MIR_BGFX_OK);
    };
    frame();
    checkStats(owner, {2, 3, bytes, bytes});
    frame();
    checkStats(owner, {2, 3, bytes, 0});
    assert(bgfx::getStats()->numDrawCallsPeak == 5);
    assert(bgfx::getStats()->transientVbUsed == 24 * sizeof(mir::reference::Vertex));
    plan.clip = {4, 8, 60, 54};
    frame();
    checkStats(owner, {0, 1, bytes, 0});
    plan.clip = {72, 0, 56, 64};
    frame();
    checkStats(owner, {0, 1, bytes, 0});
    plan.clip = {68, 0, 4, 64};
    frame();
    checkStats(owner, {2, 3, bytes, 0});
    assert(mir_bgfx_indexed_split(owner, owner, 0) == MIR_BGFX_OK);
    plan = scene(owner);
    frame();
    checkStats(owner, {3, 1, bytes, 0});
    assert(mir_bgfx_indexed_split(owner, owner, 1) == MIR_BGFX_OK);
    uint64_t next{};
    assert(mir_bgfx_resize(owner, owner, 130, 64, &next) == MIR_BGFX_OK);
    plan = scene(next);
    // Noop recreates the device during resize.
    assert(upload(owner, next) == MIR_BGFX_OK);
    assert(mir_bgfx_indexed_upload(owner, next, 31, data.data(), data.size()) == MIR_BGFX_OK);
    frame();
    uint64_t result[4]{};
    assert(mir_bgfx_indexed_stats(owner, next, result, 4) == MIR_BGFX_OK);
    assert(result[0] == 2 && result[1] == 3 && result[2] == bytes);
    assert(mir_bgfx_indexed_upload(owner, next, 31, data.data(), data.size()-1) == MIR_BGFX_INVALID);
    frame();
    assert(mir_bgfx_indexed_stats(owner, next, result, 4) == MIR_BGFX_OK);
    assert(result[0] == 2 && result[2] == bytes);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

void indexedFallback() {
    const auto owner = start();
    const auto plan = scene(owner);
    const auto data = indexedTile();
    uint64_t stats[4]{};
    assert(mir_bgfx_indexed_stats(owner, owner, nullptr, 4) == MIR_BGFX_INVALID);
    assert(mir_bgfx_indexed_stats(owner, owner, stats, 3) == MIR_BGFX_INVALID);
    assert(mir_bgfx_indexed_stats(owner, owner + 1, stats, 4) == MIR_BGFX_STALE);
    assert(mir_bgfx_indexed_upload(owner, owner, 31, data.data(), data.size()) == MIR_BGFX_RESOURCES);
    assert(mir_bgfx_indexed_upload(owner, owner, 64, data.data(), data.size()) == MIR_BGFX_LIMIT);
    assert(upload(owner, owner) == MIR_BGFX_OK);
    std::thread worker([&] {
        assert(mir_bgfx_indexed_upload(owner, owner, 31, data.data(), data.size()) == MIR_BGFX_THREAD);
        assert(mir_bgfx_indexed_stats(owner, owner, stats, 4) == MIR_BGFX_THREAD);
        assert(mir_bgfx_indexed_split(owner, owner, 1) == MIR_BGFX_THREAD);
    });
    worker.join();
    assert(mir_bgfx_indexed_upload(owner, owner + 1, 31, data.data(), data.size()) == MIR_BGFX_STALE);
    assert(mir_bgfx_indexed_upload(owner, owner, 31, nullptr, data.size()) == MIR_BGFX_INVALID);
    for (size_t size : {size_t(7), data.size() - 1, SIZE_MAX})
        assert(mir_bgfx_indexed_upload(owner, owner, 31, data.data(), size) != MIR_BGFX_OK);
    constexpr std::pair<size_t, uint8_t> mutations[]{
        {0, 0}, {3, 255}, {4, 5}, {11, 64}, {15, 255}, {19, 42}, {19, 128}, {66, 4}, {66, 1}
    };
    for (auto [offset, value] : mutations) {
        auto bad = data;
        bad[offset] = value;
        assert(mir_bgfx_indexed_upload(owner, owner, 31, bad.data(), bad.size()) != MIR_BGFX_OK);
    }
    assert(mir_bgfx_raster_atlas_frame(owner, &plan, &rotated, 1, 0) == MIR_BGFX_OK);
    checkStats(owner, {0, 1, 0, 0});
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

void indexedLimits() {
    const auto owner = start();
    const auto plan = scene(owner);
    const auto data = indexedTile(65535);
    constexpr size_t bytes = 65535 * sizeof(mir::reference::Vertex) + 12;
    auto prepare = [&](uint32_t slot) {
        assert(upload(owner, owner, slot) == MIR_BGFX_OK);
        return mir_bgfx_indexed_upload(owner, owner, slot, data.data(), data.size());
    };
    auto drain = [&] { assert(mir_bgfx_raster_atlas_frame(owner, &plan, nullptr, 0, 0) == MIR_BGFX_OK); };
    for (uint32_t i = 0; i < 8; i += 2) {
        assert(prepare(i) == MIR_BGFX_OK);
        assert(prepare(i+1) == MIR_BGFX_OK);
        assert(prepare(8) == MIR_BGFX_LIMIT);
        drain();
        checkStats(owner, {0, 0, (i+2)*bytes, 2*bytes});
    }
    assert(prepare(8) == MIR_BGFX_LIMIT);
    assert(mir_bgfx_raster_release(owner, owner, 0) == MIR_BGFX_OK);
    assert(prepare(8) == MIR_BGFX_LIMIT);
    drain();
    assert(prepare(8) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
    const auto fresh = start();
    checkStats(fresh, {});
    assert(mir_bgfx_stop(fresh) == MIR_BGFX_OK);
}

void uploadAndResidencyLimits() {
    const auto owner = start();
    auto p = scene(owner);
    const std::vector<uint8_t> pixels(8 * 1024 * 1024, 127);
    for (uint32_t slot = 0; slot < 16; ++slot) {
        assert(mir_bgfx_raster_upload(owner, owner, slot, 2048, 1024, pixels.data(), pixels.size()) == MIR_BGFX_OK);
        assert(upload(owner, owner) == MIR_BGFX_LIMIT);
        assert(mir_bgfx_raster_frame(owner, &p, &tile, 1) == MIR_BGFX_RESOURCES);
        assert(upload(owner, owner) == MIR_BGFX_LIMIT);
        assert(mir_bgfx_raster_frame(owner, &p, nullptr, 0) == MIR_BGFX_OK);
    }
    assert(upload(owner, owner) == MIR_BGFX_LIMIT);
    // Replacing a different size requires room for both textures until the frame drains.
    assert(upload(owner, owner, 0) == MIR_BGFX_LIMIT);
    assert(mir_bgfx_raster_upload(owner, owner, 0, 2048, 1024, pixels.data(), pixels.size()) == MIR_BGFX_OK);
    auto resident = tile;
    resident.slot = 0;
    assert(mir_bgfx_raster_frame(owner, &p, &resident, 1) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_release(owner, owner + 1, 0) == MIR_BGFX_STALE);
    assert(mir_bgfx_raster_release(owner, owner, 64) == MIR_BGFX_LIMIT);
    assert(mir_bgfx_raster_frame(owner, &p, &resident, 1) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_release(owner, owner, 0) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_release(owner, owner, 0) == MIR_BGFX_OK);
    assert(mir_bgfx_raster_frame(owner, &p, &resident, 1) == MIR_BGFX_RESOURCES);
    assert(upload(owner, owner, 0) == MIR_BGFX_LIMIT);
    resident.slot = 1;
    assert(mir_bgfx_raster_frame(owner, &p, &resident, 1) == MIR_BGFX_OK);
    assert(upload(owner, owner, 0) == MIR_BGFX_OK);
    resident.slot = 0;
    assert(mir_bgfx_raster_frame(owner, &p, &resident, 1) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);

    const auto fresh = start();
    for (uint32_t slot = 0; slot < 64; ++slot) assert(upload(fresh, fresh, slot) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(fresh) == MIR_BGFX_OK);
}

} // namespace

int main() {
    geometryAndBlend();
    markerVertices();
    markerScaleTransitions();
    markerImagePrecision();
    markerAntialiasing();
    markerBatches();
    submissions();
    invalidInputs();
    ownershipAndLoss();
    atlasSampling();
    mixedTiles();
    pairedTiles();
    splitTiles();
    indexedFallback();
    indexedLimits();
    uploadAndResidencyLimits();
}
