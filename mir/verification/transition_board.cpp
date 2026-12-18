/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/bgfx_raster.h>
#include <mir/raster_sample.h>
#include <mir/tile_decode.hpp>
#include <mir/tile_transition.hpp>

#include <array>
#include <stdexcept>

namespace {
#include "raster_images.inc"

using namespace mir;
using Pixels = std::vector<std::uint8_t>;

Pixels decode(unsigned index) {
    TileDecodeQueue decoder({});
    if (decoder.beginRead(1) != TileStatus::ok || decoder.completeRead(1, images[index]) != TileStatus::ok ||
        decoder.decodeOne().value().status != TileStatus::ok) throw std::runtime_error("Invalid board PNG");
    auto tile = decoder.takeUpload().value();
    if (tile.height != 64 || tile.width != (index ? 64 : 96)) throw std::runtime_error("Invalid board dimensions");
    return std::move(tile.rgba);
}

void prepare(TileTransition& transition, const Pixels& coarse, const Pixels& detail) {
    using namespace std::chrono_literals;
    if (!transition.expect(1) || !transition.replace(1, 0ms, coarse) ||
        !transition.expect(2) || !transition.replace(2, 1ms, detail)) throw std::runtime_error("Invalid board transition");
}

int upload(uint64_t owner, uint64_t generation) {
    const auto detail = decode(0);
    const Pixels labels[]{decode(8), decode(9)};
    Pixels coarse(detail.size()), glyph(detail.size()), shifted(detail.size());
    for (int y = 0; y < 64; ++y) {
        for (int x = 0; x < 96; ++x) {
            const int pos = 4 * (y * 96 + x);
            const int block = 4 * ((y / 8 * 8 + 4) * 96 + x / 8 * 8 + 4);
            std::copy_n(detail.data() + block, 4, coarse.data() + pos);
            const int u = x + 16;
            std::copy_n(labels[u / 64].data() + 4 * (y * 64 + u % 64), 4, glyph.data() + pos);
            if (x >= 4) std::copy_n(glyph.data() + pos - 16, 4, shifted.data() + pos);
        }
    }

    constexpr int ages[]{0, 24, 60, 120};
    Pixels color(detail.size()), text(detail.size());
    for (unsigned slot = 0; slot < 8; ++slot) {
        const auto mode = slot % 2 ? TileTransitionMode::adaptive : TileTransitionMode::instant;
        TileTransition photo(mode, TileTransitionContent::photo), label(mode, TileTransitionContent::labels);
        prepare(photo, coarse, detail);
        prepare(label, shifted, glyph);
        const TileTransition::Time time{1 + ages[slot / 2]};
        if (!photo.sample(time, color) || !label.sample(time, text)) return MIR_BGFX_INVALID;
        for (size_t i = 0; i < color.size(); ++i) {
            color[i] = uint8_t(text[i] + (color[i] * (255 - text[i | 3]) + 127) / 255);
        }
        const int status = mir_bgfx_raster_upload(owner, generation, slot, 96, 64, color.data(), color.size());
        if (status) return status;
    }
    return MIR_BGFX_OK;
}
} // namespace

int mir_raster_sample(uint64_t owner, const mir_bgfx_plan* plan) {
    static thread_local uint64_t loaded = 0;
    if (!owner || !plan || !plan->generation) return MIR_BGFX_INVALID;
    try {
        if (loaded != plan->generation) {
            if (int status = upload(owner, plan->generation)) return status;
            loaded = plan->generation;
        }
        const auto& clip = plan->clip;
        const float s = std::min(clip.width / 204.f, clip.height / 276.f);
        std::array<mir_raster_quad, 8> quads{};
        for (uint32_t i = 0; i < quads.size(); ++i) {
            const float x = clip.x + clip.width / 2.f + (100.f * (i % 2) - 98.f) * s;
            const float y = clip.y + clip.height / 2.f + (68.f * (i / 2) - 134.f) * s;
            const float r = x + 96*s, b = y + 64*s;
            quads[i] = {i, {x,y,r,y,r,b,x,b}, {0,0,1,0,1,1,0,1}, 255};
        }
        return mir_bgfx_raster_frame(owner, plan, quads.data(), quads.size());
    } catch (...) {
        return MIR_BGFX_RESOURCES;
    }
}
