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
    pose.pixels_per_unit = 128;
    pose.clockwise_degrees = 31;
    const auto flat = *mir::Perspective::make(pose, 800, 600, 0);
    assert(flat.maxScale({200, 150}) == 128);
    const auto tilted = *mir::Perspective::make(pose, 800, 600, 55);
    assert(!tilted.maxScale({0, -900}));
    assert(tilted.maxScale({0, -290}) < tilted.maxScale({0, 0}));
    assert(tilted.maxScale({0, 290}) > tilted.maxScale({0, 0}));
    for (double y : {-280., 0., 280.}) {
        const mir_screen_point pixel{355, y};
        const auto center = tilted.ground(pixel);
        const auto scale = tilted.maxScale(pixel);
        assert(center && scale);
        double measured = 0;
        constexpr double step = 1e-6;
        for (int i = 0; i < 2048; ++i) {
            auto sample = *center;
            const double angle = i * .0030679615757712823;
            sample.fraction_x += step * std::cos(angle);
            sample.fraction_y += step * std::sin(angle);
            const auto back = tilted.project(sample);
            assert(back);
            measured = std::max(measured, std::hypot(back->x-pixel.x, back->y-y) / step);
        }
        assert(std::abs(*scale-measured) < .001);
    }
}
