/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/marker_quad.hpp>
#include <mir/raster_sample.h>
#include <mir/tile_decode.hpp>

#include <array>

namespace {
using namespace mir;
#include "raster_images.inc"

int loadPhoto(uint64_t owner, uint64_t generation) {
    TileDecodeQueue decode({});
    if (decode.beginRead(1) != TileStatus::ok || decode.completeRead(1, images[0]) != TileStatus::ok ||
        decode.decodeOne().value().status != TileStatus::ok) return MIR_BGFX_RESOURCES;
    auto image = decode.takeUpload().value();
    if (image.width != 96 || image.height != 64) return MIR_BGFX_INVALID;
    // Saturated neighbors make any atlas bleed visible.
    std::array<uint8_t, 98*66*4> atlas;
    for (size_t i = 0; i < atlas.size(); ++i) atlas[i] = i % 4 == 1 ? 0 : 255;
    for (int y = 0; y < 64; ++y)
        std::copy_n(image.rgba.data() + y*96*4, 96*4, atlas.data() + ((y+1)*98+1)*4);
    return mir_bgfx_raster_upload(owner, generation, 0, 98, 66, atlas.data(), atlas.size());
}

int clips(uint64_t owner, const mir_bgfx_plan& plan) {
    static thread_local uint64_t generation{}, loadedOwner{};
    if (generation != plan.generation || loadedOwner != owner) {
        if (int status = loadPhoto(owner, plan.generation)) return status;
        generation = plan.generation;
        loadedOwner = owner;
    }
    const auto& view = plan.clip;
    const double edge = std::min(view.width / 3.6, view.height / 2.4);
    const double angle = std::remainder(plan.camera.clockwise_degrees, 360.) * .12;
    const double radians = angle * (std::numbers::pi / 180.);
    const double progress = .5 - .5 * std::cos(plan.camera.timestamp_nanos * 3.e-9);
    std::array<mir_marker_quad, 6> quads{};
    constexpr MarkerMask masks[]{MarkerMask::Square, MarkerMask::Rounded, MarkerMask::Circle};
    for (int i = 0; i < 6; ++i) {
        auto clip = MarkerClip::make({-32,-32,32,32}, masks[i%3], markerRadiusAt(0,32,progress),
                                     i < 3 ? MarkerAspect::Crop : MarkerAspect::Fit, {1,1,96,64,98,66}).value();
        const LocalPoint center{view.x + view.width * .5 + (i%3 - 1) * edge * 1.15,
                                view.y + view.height * .5 + (i/3 - .5) * edge * 1.15};
        PlacedSymbol placed{{}, clip.imageBox, center, std::cos(radians), std::sin(radians)};
        placed.symbol.pose = {edge / 64, angle, 1};
        quads[i] = markerQuad(placed, clip, 0);
    }
    return mir_bgfx_marker_frame(owner, &plan, quads.data(), quads.size());
}
} // namespace

int mir_marker_sample(uint64_t owner, const mir_bgfx_plan* plan, int mode) {
    if (!owner || !plan || !plan->generation || mode != 2) return MIR_BGFX_INVALID;
    try {
        return clips(owner, *plan);
    } catch (...) {
        return MIR_BGFX_RESOURCES;
    }
}
