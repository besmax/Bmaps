/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/graphics/bgfx/bgfx_plane.hpp"
#include <cassert>

int main() {
    mir_camera_snapshot pose{};
    pose.version = MIR_CAMERA_SNAPSHOT_VERSION;
    pose.pixels_per_unit = 100;
    pose.center = {INT64_MAX-8, -200, 0, 0};
    const auto a = *mir::Perspective::make(pose, 800, 600, 45);
    const mir::PlanePatch previous{{INT64_MAX-9, -201, 0, 0}, {INT64_MAX-7, -199, 0, 0},
                                    {0.f, 0.f, .5f, .5f}};
    const auto start = previous.place(a, 2, 255);
    assert(start && start->xy[0] == 300 && start->xy[1] == 200);
    const mir::PlaneGesture zoom[]{{{0,0}, {0,0}, 4, 90, 10}};
    const auto b = a.changed(zoom, 5);
    assert(b);
    const auto retained = previous.place(*b, 3, 140);
    assert(retained && retained->slot == 3 && retained->opacity == 140);
    assert(retained->xy[0] == 800 && retained->xy[1] == -100);
    assert(retained->uv[4] == .5f && retained->uv[5] == .5f);
    const mir::PlanePatch child{previous.min, pose.center, {0, 0, 1, 1}};
    const auto sharp = child.place(*b, 4, 255);
    assert(sharp && sharp->xy[4] == 400 && sharp->xy[5] == 300);
    assert(sharp->xy[0] == retained->xy[0] && sharp->xy[1] == retained->xy[1]);
    auto invalid = previous;
    invalid.max = previous.min;
    assert(!invalid.place(a, 1, 255));
    invalid = previous;
    invalid.uv[2] = 2;
    assert(!invalid.place(a, 1, 255));
}
