/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/platform/android/android_coordinator.hpp"

#include <cassert>
#include <vector>

using namespace mir::android;

namespace {
int initCode, frameCode, stopCode;
int lastBackend;
uint64_t retired;
mir_bgfx_plan lastPlan;
std::vector<char> events;
}

int mir_bgfx_start(int backend, void* window, int w, int h, uint64_t* owner) {
    events.push_back('S');
    assert(window && w == 300 && h == 200);
    lastBackend = backend;
    if (!initCode) *owner = 19;
    return initCode;
}
int mir_bgfx_frame(uint64_t owner, const mir_bgfx_plan* plans, size_t count) {
    events.push_back('F');
    assert(owner == 19 && count == 1);
    lastPlan = plans[0];
    return frameCode;
}
int mir_bgfx_resize(uint64_t owner, uint64_t generation, int w, int h, uint64_t* next) {
    assert(owner == 19 && generation == 19 && w == 500 && h == 400);
    *next = 21;
    return 0;
}
int mir_bgfx_stop(uint64_t owner) {
    events.push_back('X');
    retired = owner;
    return stopCode;
}

int main() {
    int window;
    AndroidCoordinator session(&window, 300, 200);
    initCode = MIR_BGFX_BUSY;
    assert(session.start(Backend::vulkan).outcome == Outcome::terminal);
    assert(events == std::vector<char>{'S'} && !session.owner());

    events.clear();
    initCode = 0;
    frameCode = MIR_BGFX_INVALID;
    assert(session.start(Backend::vulkan).outcome == Outcome::terminal);
    assert((events == std::vector<char>{'S', 'F', 'X'}));
    assert(!session.owner() && retired == 19);

    events.clear();
    frameCode = 0;
    assert(session.start(Backend::gles).outcome == Outcome::ready);
    assert(lastBackend == 2 && session.owner() == 19);
    assert(lastPlan.generation == 19 && lastPlan.clip.width == 300 && lastPlan.clip.height == 200);
    assert(lastPlan.camera.version == MIR_CAMERA_SNAPSHOT_VERSION && lastPlan.camera.pixels_per_unit > 0);
    assert(lastPlan.marker_radius > 0);
    assert(session.resize(500, 400) == 0 && session.owner() == 19);
    assert(session.frame() == 0 && lastPlan.generation == 21 && lastPlan.clip.width == 500);
    stopCode = MIR_BGFX_THREAD;
    assert(session.stop().outcome == Outcome::terminal && session.owner() == 19);
    stopCode = 0;
    assert(session.stop().outcome == Outcome::ready && !session.owner());
}
