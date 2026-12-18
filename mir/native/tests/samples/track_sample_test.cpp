/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/samples/track_sample.h>
#include <mir/geometry/track_blocks.hpp>

#undef NDEBUG
#include <cassert>
#include <algorithm>
#include <cmath>
#include <vector>

namespace {
uint64_t owner = 7;
mir_bgfx_plan plan{};
int uploadStatus, frameStatus;
unsigned uploads, frames;
mir_camera_snapshot camera{};
std::vector<mir_raster_quad> submitted;

void checkCutout() {
    const auto& clip = plan.clip;
    const bool portrait = clip.height > clip.width;
    const double span = std::max(clip.width, clip.height) / camera.pixels_per_unit;
    assert(span >= 2200 && span <= 3500);
    assert(submitted.size() > 5000);
    float previous = 0, gap = 0;
    for (const auto& q : submitted) {
        float along = q.xy[portrait ? 1 : 0];
        if (previous) gap = std::max(gap, along - previous);
        previous = along;
    }
    // A segment break must leave real space, even across block boundaries.
    assert(gap > .005 * std::max(clip.width, clip.height));
}

void render() {
    const auto before = frames;
    assert(mir_track_sample(owner, &plan) == MIR_BGFX_OK);
    assert(frames == before + 1);
    checkCutout();
}
} // namespace

int mir_bgfx_raster_upload(uint64_t id, uint64_t generation, uint32_t slot, uint32_t width,
                           uint32_t height, const uint8_t* pixels, size_t bytes) {
    assert(id == owner && generation == plan.generation && slot == 63);
    assert(width == 1 && height == 1 && bytes == 4 && pixels && pixels[3] == 255);
    assert(pixels[0] > 100 || pixels[1] > 100 || pixels[2] > 100);
    ++uploads;
    return uploadStatus;
}

int mir_bgfx_raster_frame(uint64_t id, const mir_bgfx_plan* frame,
                          const mir_raster_quad* quads, size_t count) {
    assert(id == owner && frame && frame->generation == plan.generation);
    assert(frame->scene_revision == plan.scene_revision);
    assert(frame->camera.revision == plan.camera.revision);
    assert(frame->camera.timestamp_nanos == plan.camera.timestamp_nanos);
    const auto& clip = frame->clip;
    assert(clip.x == plan.clip.x && clip.y == plan.clip.y);
    assert(clip.width == plan.clip.width && clip.height == plan.clip.height);
    assert(uploads && quads && count && count <= 20000 && count * 6 * 64 <= 4 * 1024 * 1024);
    for (size_t i = 0; i < count; ++i) {
        const auto& q = quads[i];
        assert(q.slot == 63 && q.opacity == 255);
        for (auto uv : q.uv) assert(uv == .5f);
        const auto& p = q.xy;
        assert(p[4] == p[6] && p[5] == p[7]);
        for (int j = 0; j < 6; j += 2) {
            assert(p[j] >= clip.x && p[j] <= clip.x + clip.width);
            assert(p[j+1] >= clip.y && p[j+1] <= clip.y + clip.height);
        }
    }
    camera = frame->camera;
    submitted.assign(quads, quads + count);
    ++frames;
    return frameStatus;
}

int main() {
    assert((mir::track_detail::split(-0x1p-56) == mir::PlaneAxis{0, 0}));
    assert((mir::track_detail::split(-0x1p-52) == mir::PlaneAxis{-1, 1 - 0x1p-52}));
    plan.generation = owner;
    plan.scene_revision = 31;
    plan.camera = {MIR_CAMERA_SNAPSHOT_VERSION, 0, 5, 0, {}, 1, 0};
    assert(mir_track_sample(owner, nullptr) == MIR_BGFX_INVALID);
    assert(mir_track_sample(owner, &plan) == MIR_BGFX_INVALID);
    plan.clip = {23, 41, 1280, 720};
    assert(mir_track_sample(0, &plan) == MIR_BGFX_INVALID);
    plan.generation = 0;
    assert(mir_track_sample(owner, &plan) == MIR_BGFX_INVALID);
    plan.generation = owner;
    plan.camera.pixels_per_unit = 0;
    assert(mir_track_sample(owner, &plan) == MIR_BGFX_INVALID);
    plan.camera.pixels_per_unit = 1;
    assert(!uploads && !frames);

    uploadStatus = MIR_BGFX_LIMIT;
    assert(mir_track_sample(owner, &plan) == MIR_BGFX_LIMIT);
    assert(uploads == 1 && !frames);
    uploadStatus = MIR_BGFX_OK;
    render();
    const auto first = submitted;
    const auto start = camera;
    render();
    assert(first.size() == submitted.size());
    for (size_t i = 0; i < first.size(); ++i)
        assert(std::equal(first[i].xy, first[i].xy + 8, submitted[i].xy));

    plan.camera.timestamp_nanos = 1'000'000'000;
    ++plan.camera.revision;
    render();
    assert(start.center.tile_x != camera.center.tile_x);
    assert(start.pixels_per_unit != camera.pixels_per_unit && first.size() != submitted.size());
    assert(plan.camera.center.tile_x == 0 && plan.camera.pixels_per_unit == 1);
    ++plan.generation;
    plan.clip = {0, 0, 1080, 2400};
    for (int i = 0; i < 80; ++i) {
        plan.camera.timestamp_nanos += 250'000'000;
        ++plan.camera.revision;
        render();
    }
    frameStatus = MIR_BGFX_STALE;
    assert(mir_track_sample(owner, &plan) == frameStatus);
    assert(uploads == 2);
    frameStatus = MIR_BGFX_OK;
    owner = plan.generation = 19;
    render();
    assert(uploads == 3);
}
