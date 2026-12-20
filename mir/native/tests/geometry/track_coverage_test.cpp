/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_raster.hpp>

#include <cassert>

using namespace mir;

int main() {
    TrackBlocks blocks;
    assert(blocks.append({{-36, 0}, {-7, 0}}));
    assert(blocks.append({{5, 0}, {8, 0}}));
    assert(blocks.append({{33, 0}, {-12, 0}}));
    const auto path = *MeasuredTrack::prepare(blocks.snapshot());
    constexpr mir_camera_snapshot view{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
    constexpr unsigned width = 50, height = 28;
    std::array<std::uint8_t, width * height * 4> pixels{};
    const auto clear = pixels;
    assert(!rasterTrack(path, view, 3.17, 0xffffffff, {width, height, pixels, 2048}));
    assert(pixels == clear);
    assert(rasterTrack(path, view, 3.17, 0xffffffff, {width, height, pixels}));
    auto inside = [](double x, double y, double dx, double dy) {
        const double t = std::clamp(((x - 30) * dx + (y - 22) * dy) / (dx * dx + dy * dy), 0., 1.);
        return std::hypot(x - 30 - dx * t, y - 22 - dy * t) < 3.17 / 2;
    };
    for (unsigned y = 0; y < height; ++y) {
        for (unsigned x = 0; x < width; ++x) {
            unsigned count = 0;
            for (int i = 0; i < 64; ++i) {
                const double u = x + (i % 8 + .5) / 8, v = y + (i / 8 + .5) / 8;
                if (inside(u, v, -41, -15) || inside(u, v, 28, -20)) ++count;
            }
            assert(pixels[(y * width + x) * 4 + 3] == (count * 255 + 32) / 64);
        }
    }
}
