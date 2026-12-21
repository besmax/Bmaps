/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../src/camera/perspective.hpp"
#include <cassert>
#include <cmath>

int main() {
    mir_camera_snapshot pose{};
    pose.version = MIR_CAMERA_SNAPSHOT_VERSION;
    pose.pixels_per_unit = 256;
    pose.center = {INT64_MAX-50, INT64_MIN+50, .25, .75};
    const auto initial = mir::Perspective::make(pose, 800, 600, 35);
    assert(initial);
    const mir::PerspectiveFrame frame{{3, 5}, *initial};
    assert(!frame.pick({4, 5}, {0, 0}));
    assert(!frame.pick({3, 4}, {0, 0}));
    assert(!frame.pick({3, 5}, {401, 0}));
    const auto hit = frame.pick({3, 5}, {-125, -235});
    assert(hit);
    const mir::PlaneGesture changes[]{
        {{-125, -235}, {90, 160}, 2, 60, 15},
        {{90, 160}, {160, -120}, .75, -15, -5}
    };
    const auto result = initial->changed(changes, 210);
    assert(result && result->pitch() == 45);
    assert(result->pose().pixels_per_unit == 384 && result->pose().clockwise_degrees == 45);
    assert(result->pose().revision == 1 && result->pose().timestamp_nanos == 210);
    const auto moved = result->project(*hit);
    assert(moved && std::abs(moved->x-160) < 1e-9 && std::abs(moved->y+120) < 1e-9);

    const mir::PlaneGesture bad[]{changes[0], {{0, 0}, {0, 0}, 1, 0, 10}};
    assert(!initial->changed(bad, 100));
    assert(!initial->changed({}, 100));
    assert(!initial->changed(changes, -1));
    assert(initial->pose().revision == 0 && initial->pitch() == 35);
    assert(initial->pose().center.fraction_x == .25);
    for (double multiplier : {0., -1., HUGE_VAL}) {
        auto invalid = changes[0];
        invalid.multiplier = multiplier;
        assert(!initial->changed({&invalid, 1}, 100));
    }
    pose.revision = INT64_MAX;
    assert(!mir::Perspective::make(pose, 800, 600, 30)->changed(changes, 210));
}
