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
#include <limits>

using mir::Perspective;

int main() {
    mir_camera_snapshot pose{};
    pose.version = MIR_CAMERA_SNAPSHOT_VERSION;
    pose.pixels_per_unit = 100;
    for (double bearing : {0., 90., -42.5, 720.}) {
        pose.clockwise_degrees = bearing;
        const auto flat = Perspective::make(pose, 801, 601, 0);
        const mir_plane_point point{1, -2, .125, .75};
        mir_screen_point expected{};
        assert(flat && mir_camera_project(&pose, point, &expected) == MIR_OK);
        const auto pixel = flat->project(point);
        assert(pixel && pixel->x == expected.x && pixel->y == expected.y);
        for (double pitch : {0., 30., 55.}) {
            const auto view = Perspective::make(pose, 801, 601, pitch);
            assert(view);
            for (double x : {-400.5, 0., 400.5}) for (double y : {-300.5, 0., 300.5}) {
                const auto hit = view->ground({x, y});
                assert(hit);
                const auto back = view->project(*hit);
                assert(back && std::abs(back->x-x) < 1e-9 && std::abs(back->y-y) < 1e-9);
            }
        }
    }
    pose.clockwise_degrees = 0;
    const auto view = Perspective::make(pose, 800, 200, 45);
    assert(view);
    const auto far = view->project({1, -1, 0, 0});
    const auto near = view->project({1, 1, 0, 0});
    // f = 100 * (1 + sqrt(2)). A unit step changes depth by 100 / sqrt(2).
    const double ratio = 1 / (2 + std::sqrt(2.));
    assert(far && std::abs(far->x - 100/(1+ratio)) < 1e-10);
    assert(near && std::abs(near->y - 100) < 1e-10);
    assert(!view->ground({0, -100*(1+std::sqrt(2.))}));
    assert(!view->ground({0, -500}));
    assert(!view->ground({NAN, 1}));
    assert(!view->project({0, 4, 0, 0}));
    assert(!view->project({0, -30, 0, 0}));
    assert(!view->project({0, 3, 0, .4}));
    assert(!Perspective::make(pose, 0, 200, 0));
    assert(!Perspective::make(pose, 800, -1, 0));
    for (double pitch : {-1., 90., std::numeric_limits<double>::quiet_NaN()})
        assert(!Perspective::make(pose, 800, 200, pitch));

    pose.center = {INT64_MAX, INT64_MIN, .5, .5};
    const auto edge = Perspective::make(pose, 800, 200, 45);
    assert(edge && !edge->ground({100, 0}));
    const auto subpixel = edge->ground({.125, 0});
    assert(subpixel && subpixel->tile_x == INT64_MAX && subpixel->fraction_x == .50125);
    pose.pixels_per_unit = 0;
    assert(!Perspective::make(pose, 800, 200, 0));
}
