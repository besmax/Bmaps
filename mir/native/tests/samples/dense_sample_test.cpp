/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/samples/dense_sample.h>
#include <mir/graphics/bgfx/bgfx_raster.h>

#undef NDEBUG
#include <cassert>
#include <algorithm>
#include <array>
#include <cmath>
#include <map>
#include <set>
#include <vector>

namespace {
struct Texture {
    unsigned width, height;
    std::vector<uint8_t> pixels;
};

std::map<unsigned, Texture> textures;
std::vector<mir_marker_quad> submitted;
unsigned uploads;
size_t uploadedBytes;
int uploadStatus, frameStatus;
uint64_t currentOwner = 7;

mir_dense_stats render(mir_bgfx_plan& plan, int mode) {
    uploads = uploadedBytes = 0;
    plan.camera.timestamp_nanos += 16000000;
    ++plan.camera.revision;
    mir_dense_stats stats{};
    assert(mir_dense_sample(currentOwner, &plan, mode, &stats) == MIR_BGFX_OK);
    assert(stats.visible == 10000 && stats.animated == 10000 && submitted.size() == stats.visible);
    assert(stats.uploads == uploads && stats.upload_bytes == uploadedBytes);
    assert(stats.uploads <= 2 && stats.decoded_bytes <= 2 * 200 * 8 * 8 * 4);
    size_t resident = 0;
    for (auto& [slot, tex] : textures) resident += tex.pixels.size();
    assert(stats.resident_bytes == resident && stats.resident_textures == textures.size());
    unsigned batches = 0, placeholders = 0;
    for (size_t i = 0; i < submitted.size(); ++i) {
        const auto& q = submitted[i];
        const auto slot = q.quad.slot;
        batches += !i || submitted[i-1].quad.slot != slot;
        placeholders += textures.at(slot).width == 1;
        assert(q.scale > 0 && q.quad.opacity && q.radius >= 0);
        for (size_t v = 0; v < 8; v += 2) {
            assert(q.quad.xy[v] >= plan.clip.x && q.quad.xy[v] < plan.clip.x + plan.clip.width);
            assert(q.quad.xy[v+1] >= plan.clip.y && q.quad.xy[v+1] < plan.clip.y + plan.clip.height);
        }
    }
    assert(stats.placeholders == placeholders && stats.batches == batches);
    assert(stats.frame_ns > 0);
    return stats;
}

void checkArt(size_t expected) {
    std::set<std::array<uint8_t, 256>> unique;
    for (const auto& q : submitted) {
        const auto& tex = textures.at(q.quad.slot);
        int x = std::lround(q.uv_min[0] * tex.width - .5);
        int y = std::lround(q.uv_min[1] * tex.height - .5);
        assert(x >= 0 && y >= 0 && unsigned(x + 8) <= tex.width && unsigned(y + 8) <= tex.height);
        assert(std::abs(q.uv_max[0] * tex.width - x - 7.5) < 1e-4);
        assert(std::abs(q.uv_max[1] * tex.height - y - 7.5) < 1e-4);
        std::array<uint8_t, 256> image;
        for (int row = 0; row < 8; ++row)
            std::copy_n(tex.pixels.begin() + 4*((y+row)*tex.width+x), 32, image.begin()+row*32);
        assert(!std::equal(image.begin(), image.end()-4, image.begin()+4));
        unique.insert(image);
    }
    assert(unique.size() == expected);
}
} // namespace

int mir_bgfx_raster_upload(uint64_t owner, uint64_t generation, uint32_t slot, uint32_t w, uint32_t h,
                           const uint8_t* pixels, size_t bytes) {
    assert(owner == currentOwner && generation && slot < 64 && bytes == w*h*4);
    if (uploadStatus) return uploadStatus;
    assert(!textures.contains(slot));
    textures.emplace(slot, Texture{w,h,{pixels,pixels+bytes}});
    ++uploads;
    uploadedBytes += bytes;
    return MIR_BGFX_OK;
}

int mir_bgfx_marker_frame(uint64_t owner, const mir_bgfx_plan*, const mir_marker_quad* quads, size_t count) {
    assert(owner == currentOwner && count == 10000 && count * 6 * 64 <= 4*1024*1024);
    submitted.assign(quads, quads+count);
    return frameStatus;
}

int main() {
    mir_bgfx_plan plan{};
    plan.generation = currentOwner;
    plan.clip = {20,30,820,460};
    plan.camera = {MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
    mir_dense_stats sentinel{};
    sentinel.visible = 77;
    assert(mir_dense_sample(currentOwner, &plan, 2, &sentinel) == MIR_BGFX_INVALID);
    assert(sentinel.visible == 77 && textures.empty());
    assert(render(plan, 3).placeholders == 10000);
    plan.camera.center = {-1, -1, 0x1.fffffffffffffp-1, 0x1.fffffffffffffp-1};
    auto shared = render(plan, 3);
    assert(shared.placeholders == 0 && shared.batches == 1 && shared.resident_textures == 2);
    checkArt(1);
    auto previous = submitted;
    assert(render(plan, 3).uploads == 0);
    for (size_t i = 0; i < previous.size(); ++i)
        assert(!std::equal(previous[i].quad.xy, previous[i].quad.xy + 8, submitted[i].quad.xy));

    assert(render(plan, 4).placeholders == 10000);
    uploadStatus = MIR_BGFX_LIMIT;
    assert(mir_dense_sample(currentOwner, &plan, 4, &sentinel) == uploadStatus && sentinel.visible == 77);
    uploadStatus = 0;
    for (unsigned frame = 0; frame < 25; ++frame) {
        auto stats = render(plan, 4);
        assert(stats.uploads == 2 && stats.placeholders == 10000 - (frame+1)*400);
        assert(stats.batches == unsigned((frame+1)*2 + (frame != 24)));
    }
    checkArt(10000);
    assert(textures.size() == 52);
    ++plan.generation;
    plan.camera.clockwise_degrees = 32;
    plan.camera.center = {17,-43,.2,.9};
    plan.camera.pixels_per_unit = 2.5;
    auto warm = render(plan, 4);
    assert(warm.uploads == 0 && warm.placeholders == 0 && warm.decoded_bytes == 0);
    assert(render(plan, 3).uploads == 0);
    frameStatus = MIR_BGFX_STALE;
    assert(mir_dense_sample(currentOwner, &plan, 3, &sentinel) == frameStatus && sentinel.visible == 77);
    textures.clear();
    frameStatus = 0;
    currentOwner = plan.generation = 21;
    assert(render(plan, 4).placeholders == 10000 && textures.size() == 1);
}
