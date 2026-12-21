/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/graphics/bgfx/bgfx_plane.hpp"
#include <cassert>
#include <cmath>

int main() {
    mir_camera_snapshot pose{};
    pose.version = MIR_CAMERA_SNAPSHOT_VERSION;
    pose.pixels_per_unit = 100;
    const auto view = *mir::Perspective::make(pose, 800, 600, 45);
    for (bool homogeneous : {false, true}) {
        const auto matrix = view.clipTransform(homogeneous);
        for (int y = -25; y <= 12; ++y) {
            const mir_plane_point point{1, y, 0, 0};
            const double flatY = -y / 3.;
            const double depth = matrix[7] * flatY + matrix[15];
            const double z = matrix[6] * flatY + matrix[14];
            const auto pixel = view.project(point);
            assert(bool(pixel) == (z <= depth && z >= (homogeneous ? -depth : 0.)));
            if (!pixel) continue;
            assert(std::abs(pixel->x - 100 * matrix[0] / depth) < .001);
            assert(std::abs(pixel->y + 300 * flatY * matrix[5] / depth) < .005);
        }
    }

    uint64_t owner{};
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, 800, 600, &owner) == MIR_BGFX_OK);
    constexpr uint8_t white[]{255, 255, 255, 255};
    assert(mir_bgfx_raster_upload(owner, owner, 0, 1, 1, white, 4) == MIR_BGFX_OK);
    constexpr mir_raster_quad draws[]{{0, {0,0,800,0,800,600,0,600}, {0,0,1,0,1,1,0,1}, 255}};
    assert(mir::submitPlane(owner, {{owner, 1}, view}, draws) == MIR_BGFX_OK);
    const auto resized = *mir::Perspective::make(pose, 800, 601, 45);
    assert(mir::submitPlane(owner, {{owner, 2}, resized}, draws) == MIR_BGFX_INVALID);
    assert(mir::submitPlane(owner, {{owner, 3}, view}, draws) == MIR_BGFX_OK);
    assert(mir::submitPlane(owner, {{owner, 2}, view}, draws) == MIR_BGFX_STALE);
    const auto flat = *mir::Perspective::make(pose, 800, 600, 0);
    assert(mir::submitPlane(owner, {{owner, 4}, flat}, draws) == MIR_BGFX_OK);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}
