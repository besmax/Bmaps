/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_raster.h>
#include <mir/samples/raster_sample.h>
#include <mir/raster/raster.hpp>
#include <mir/raster/tile_border.hpp>
#include <mir/raster/tile_decode.hpp>

#include <array>
#include <cmath>
#include <numbers>

namespace {
#include "raster_images.inc"

struct Placement {
    int layer, x, y;
    uint8_t opacity = 255;
};

constexpr Placement layout[]{
    {0,-48,-172},
    {1,-64,-100}, {1,0,-100}, {1,-64,-36}, {1,0,-36},
    {2,-64,-100,128}, {2,0,-100,128}, {2,-64,-36,128},
    {3,-64,-100}, {3,0,-100},
    {4,-64,36}, {4,0,36},
    {5,-64,108}, {5,0,108}
};

constexpr auto count = std::size(images);
static_assert(count == std::size(layout));
using Quads = std::array<mir_raster_quad, count>;
using Tiles = std::array<mir::TileUpload, count>;

mir::TileNeighbors neighbors(const Tiles& tiles, Placement p) {
    auto at = [&](int dx, int dy) -> std::optional<mir::RgbaTileView> {
        for (size_t i = 0; i < count; ++i) {
            const auto& q = layout[i];
            if (q.layer == p.layer && q.x == p.x + dx * 64 && q.y == p.y + dy * 64)
                return mir::RgbaTileView{64, 64, tiles[i].rgba};
        }
        return {};
    };
    return {at(-1,0), at(1,0), at(0,-1), at(0,1), at(-1,-1), at(1,-1), at(-1,1), at(1,1)};
}

int load(uint64_t owner, uint64_t generation, Quads& quads) {
    mir::TileDecodeQueue decoder({});
    Tiles tiles;
    for (size_t i = 0; i < count; ++i) {
        const auto id = i + 1;
        if (decoder.beginRead(id) != mir::TileStatus::ok ||
            decoder.completeRead(id, images[i]) != mir::TileStatus::ok) return MIR_BGFX_RESOURCES;
        const auto decoded = decoder.decodeOne();
        if (!decoded || decoded->status != mir::TileStatus::ok) return MIR_BGFX_RESOURCES;
        auto tile = decoder.takeUpload();
        if (!tile || tile->width != (i == 0 ? 96 : 64) || tile->height != 64 ||
            !mir::mixRasterRgba8(tile->rgba, tile->rgba, 1, tile->rgba) ||
            !decoder.finishUpload(id)) return MIR_BGFX_RESOURCES;
        tiles[i] = std::move(*tile);
    }
    for (uint32_t i = 0; i < count; ++i) {
        const auto& t = tiles[i];
        const auto b = mir::makeTileBorder({int(t.width), int(t.height), t.rgba}, neighbors(tiles, layout[i]));
        if (!b) return MIR_BGFX_RESOURCES;
        const int status = mir_bgfx_raster_upload(owner, generation, i, b->width, b->height,
                                                  b->rgba.data(), b->rgba.size());
        if (status) return status;
        quads[i] = {i, {}, {b->u0,b->v0, b->u1,b->v0, b->u1,b->v1, b->u0,b->v1}, layout[i].opacity};
    }
    return MIR_BGFX_OK;
}

void project(Quads& quads, const mir_bgfx_plan& p) {
    const auto angle = std::remainder(p.camera.clockwise_degrees, 360.) * std::numbers::pi / 180.;
    const double scale = std::min(p.clip.width / 144., p.clip.height / 360.) *
                         std::sqrt(p.camera.pixels_per_unit);
    const double c = std::cos(angle) * scale, s = std::sin(angle) * scale;
    const double centerX = p.clip.x + p.clip.width * .5;
    const double centerY = p.clip.y + p.clip.height * .5;
    const double cx = centerX + (p.marker_x - centerX) * .1;
    const double cy = centerY + (p.marker_y - centerY) * .1;
    for (auto& q : quads) {
        const auto& tile = layout[q.slot];
        for (int i = 0; i < 4; ++i) {
            const int x = tile.x + ((i == 1 || i == 2) ? (q.slot == 0 ? 96 : 64) : 0);
            const int y = tile.y + (i >= 2 ? 64 : 0);
            q.xy[i*2] = float(cx + x*c - y*s);
            q.xy[i*2+1] = float(cy + x*s + y*c);
        }
    }
}
} // namespace

int mir_raster_sample(uint64_t owner, const mir_bgfx_plan* plan) {
    if (!plan || !owner || !plan->generation) return MIR_BGFX_INVALID;
    // The coordinator issues unique generations across restarts. GPU slots belong to that generation.
    static thread_local uint64_t loaded = 0, loadedOwner = 0;
    static thread_local Quads quads{};
    try {
        if (loadedOwner == owner && loaded && loaded != plan->generation) {
            project(quads, *plan);
            const int status = mir_bgfx_raster_frame(owner, plan, quads.data(), count);
            if (status == MIR_BGFX_OK) loaded = plan->generation;
            if (status != MIR_BGFX_RESOURCES) return status;
        }
        if (loadedOwner != owner || loaded != plan->generation) {
            Quads replacement{};
            if (int status = load(owner, plan->generation, replacement)) return status;
            quads = replacement;
            loadedOwner = owner;
            loaded = plan->generation;
        }
        project(quads, *plan);
        return mir_bgfx_raster_frame(owner, plan, quads.data(), count);
    } catch (...) {
        return MIR_BGFX_RESOURCES;
    }
}
