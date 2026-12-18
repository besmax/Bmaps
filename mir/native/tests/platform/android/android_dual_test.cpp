/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/platform/android/android_dual.hpp"

#include <cassert>
#include <vector>

using namespace mir::android;

namespace {
int a, b;
int addCode, resizeCode, removeCode, frameCode;
uint64_t token = 30;
uint64_t resized, removed;
std::vector<mir_bgfx_plan> submitted;
}

int mir_bgfx_start(int renderer, void* window, int w, int h, uint64_t* owner) {
    assert(window == &a && renderer == MIR_BGFX_VULKAN && w == 300 && h == 200);
    *owner = ++token;
    return 0;
}
int mir_bgfx_add(uint64_t owner, void* window, int w, int h, uint64_t* generation) {
    assert(owner == 31 && window == &b && w == 400 && h == 240);
    if (!addCode) *generation = ++token;
    return addCode;
}
int mir_bgfx_resize(uint64_t owner, uint64_t generation, int w, int h, uint64_t* next) {
    assert(owner == 31 && w == 500 && h == 250);
    resized = generation;
    if (!resizeCode) *next = ++token;
    return resizeCode;
}
int mir_bgfx_remove(uint64_t owner, uint64_t generation) {
    assert(owner == 31);
    removed = generation;
    return removeCode;
}
int mir_bgfx_frame(uint64_t owner, const mir_bgfx_plan* plans, size_t count) {
    assert(owner == 31);
    submitted.assign(plans, plans + count);
    return frameCode;
}
int mir_bgfx_stop(uint64_t owner) {
    assert(owner == 31);
    return 0;
}

int main() {
    // revision, camera x/y, marker x/y, clip inset, RGB
    MapScene left{7, -15, 4, 101, 55, 10, 0xabcdef};
    MapScene right{12, 8, 29, 100, 91, 24, 0x123456};
    AndroidCoordinator primary(&a, 300, 200);
    AndroidDual maps(primary);
    assert(primary.start(Backend::vulkan, &left).outcome == Outcome::ready);
    assert(submitted.size() == 1 && submitted[0].generation == 31);
    assert(submitted[0].clip.width == 280 && submitted[0].scene_revision == 7);
    addCode = MIR_BGFX_LIMIT;
    assert(maps.add(&b, 400, 240) == MIR_BGFX_LIMIT);
    assert(maps.frame(left, nullptr) == 0 && submitted.size() == 1);
    addCode = 0;
    assert(maps.add(&b, 400, 240) == 0);
    assert(maps.add(&b, 400, 240) != 0);
    assert(maps.frame(left, nullptr) != 0 && submitted.size() == 1);
    assert(maps.frame(left, &right) == 0 && submitted.size() == 2);
    const auto first = submitted[0], second = submitted[1];
    assert(first.generation == 31 && second.generation == 32);
    assert(first.clip.x == 10 && first.clip.y == 10 && first.clip.height == 180);
    assert(second.clip.x == 24 && second.clip.y == 24 && second.clip.width == 352 && second.clip.height == 192);
    assert(first.grid_rgb == 0xabcdef && second.grid_rgb == 0x123456);
    assert(first.camera.center.tile_x == -15 && second.camera.center.tile_y == 29);
    assert(first.camera.revision == 7 && second.scene_revision == 12 && second.camera.revision == 12);
    assert(first.camera.version == MIR_CAMERA_SNAPSHOT_VERSION && second.camera.pixels_per_unit == 1);
    assert(first.marker_x == 101 && second.marker_y == 91 && second.marker_radius > 0);

    resizeCode = MIR_BGFX_STALE;
    assert(maps.resizeSecondary(500, 250) == MIR_BGFX_STALE && resized == 32);
    assert(maps.frame(left, &right) == 0 && submitted[1].clip.width == 352 && submitted[1].generation == 32);
    resizeCode = 0;
    assert(maps.resizeSecondary(500, 250) == 0 && resized == 32);
    assert(maps.frame(left, &right) == 0 && submitted[1].clip.width == 452 && submitted[1].generation == 33);
    assert(submitted[0].generation == 31 && submitted[0].clip.width == 280);
    assert(primary.resize(500, 250) == 0 && resized == 31 && primary.owner() == 31);
    assert(maps.frame(left, &right) == 0 && submitted[0].clip.width == 480);
    assert(submitted[0].generation == 34 && submitted[1].generation == 33);
    removeCode = MIR_BGFX_BUSY;
    assert(maps.remove() == MIR_BGFX_BUSY && removed == 33);
    assert(maps.frame(left, &right) == 0 && submitted[1].generation == 33);
    removeCode = 0;
    assert(maps.remove() == 0 && removed == 33);
    assert(maps.frame(left, &right) != 0);
    assert(maps.frame(left, nullptr) == 0 && submitted.size() == 1 && submitted[0].generation == 34);
    assert(maps.add(&b, 400, 240) == 0);
    frameCode = MIR_BGFX_STALE;
    assert(maps.frame(left, &right) == MIR_BGFX_STALE && submitted[1].generation == 35);
    assert(maps.remove() == 0 && removed == 35);
    assert(primary.stop().outcome == Outcome::ready);
}
