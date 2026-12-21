/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../src/camera/perspective.hpp"
#include <cassert>

int main() {
    mir_camera_snapshot pose{};
    pose.version = MIR_CAMERA_SNAPSHOT_VERSION;
    pose.pixels_per_unit = 0x1p-63;
    const auto camera = mir::Perspective::make(pose, 800, 600, 0);
    const mir::PlaneGesture impossible[]{{{0,0}, {1,0}, 1, 0, 0}};
    assert(camera && !camera->changed(impossible, 1));
    const mir::PlaneGesture valid[]{{{0,0}, {.5,0}, 1, 0, 0}};
    const auto result = camera->changed(valid, 1);
    assert(result && result->project(pose.center)->x == .5);
}
