/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/track_sample.h>
#include <mir/track_blocks.hpp>

#include <algorithm>
#include <cmath>
#include <optional>
#include <vector>

namespace {
constexpr uint32_t colorSlot = 63;
// The coordinator expands even a degenerate quad into six 64-byte vertices.
constexpr size_t quadLimit = std::min<size_t>(20'000, 4 * 1024 * 1024 / (6 * 64));
constexpr int64_t pointCount = 1'000'000;

mir::PlaneAxis split(double value) {
    const auto tile = std::floor(value);
    return {int64_t(tile), value - tile};
}

std::optional<mir::TrackSnapshot> makeTrack() {
    mir::TrackBlocks track;
    constexpr int64_t segmentLength = 1200;
    for (int64_t i = 0; i < pointCount; ++i) {
        const auto x = i + 64 * (i / segmentLength);
        const double y = 290 * std::sin(i / 230.) + 120 * std::sin(i / 79.) +
                         48 * std::sin(i / 31.) + 16 * std::sin(i / 13.);
        if (!track.append({{x, 0}, split(y)}, i % segmentLength == 0)) return {};
    }
    return track.snapshot();
}

mir_bgfx_plan trackPlan(mir_bgfx_plan plan) {
    auto& camera = plan.camera;
    const auto& clip = plan.clip;
    const double seconds = camera.timestamp_nanos * 1.e-9;
    const auto x = split(pointCount * .5 + 1650 * std::sin(seconds * .45));
    camera.center = {x.tile, 0, x.fraction, 0};
    camera.clockwise_degrees = clip.height > clip.width ? 90 : 0;
    // At most 3300 unit-spaced points, with room for bevels and clipped end strips.
    const double span = 2900 + 400 * std::cos(seconds * .8);
    camera.pixels_per_unit = std::max(clip.width, clip.height) / span;
    return plan;
}

int draw(uint64_t owner, const mir_bgfx_plan& frame) {
    static const auto track = makeTrack();
    if (!track) return MIR_BGFX_RESOURCES;
    static thread_local std::vector<mir_raster_quad> quads;
    quads.clear();
    quads.reserve(quadLimit);
    const auto& clip = frame.clip;
    const mir::LocalPoint viewport{double(clip.width), double(clip.height)};
    const auto width = std::clamp(std::min(viewport.x, viewport.y) * .009, 2., 16.);
    const auto stats = mir::strokeTrack(*track, frame.camera, viewport, width,
        [&](mir::GpuPoint a, mir::GpuPoint b, mir::GpuPoint c) {
            if (quads.size() == quadLimit) return;
            quads.push_back({colorSlot,
                {a.x + clip.x, a.y + clip.y, b.x + clip.x, b.y + clip.y,
                 c.x + clip.x, c.y + clip.y, c.x + clip.x, c.y + clip.y},
                {.5f, .5f, .5f, .5f, .5f, .5f, .5f, .5f}, 255});
        });
    if (!stats) return MIR_BGFX_INVALID;
    if (stats->triangles > quadLimit) return MIR_BGFX_LIMIT;

    // A swap-chain resize changes the generation but preserves sampled textures.
    static thread_local uint64_t loadedOwner = 0;
    if (loadedOwner != owner) {
        constexpr uint8_t color[] = {51, 238, 195, 255};
        if (int status = mir_bgfx_raster_upload(owner, frame.generation, colorSlot, 1, 1,
                                                color, sizeof(color))) return status;
        loadedOwner = owner;
    }
    const int status = mir_bgfx_raster_frame(owner, &frame, quads.data(), quads.size());
    if (status == MIR_BGFX_RESOURCES) loadedOwner = 0;
    return status;
}
} // namespace

int mir_track_sample(uint64_t owner, const mir_bgfx_plan* plan) {
    if (!owner || !plan || !plan->generation) return MIR_BGFX_INVALID;
    const auto& clip = plan->clip;
    mir_screen_point center{};
    if (clip.x < 0 || clip.y < 0 || clip.width <= 0 || clip.height <= 0 ||
        mir_camera_project(&plan->camera, plan->camera.center, &center) != MIR_OK)
        return MIR_BGFX_INVALID;
    try {
        return draw(owner, trackPlan(*plan));
    } catch (...) {
        return MIR_BGFX_RESOURCES;
    }
}
