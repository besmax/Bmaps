/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_gradient.hpp>

#include <cassert>

using namespace mir;

int main() {
    TrackBlocks blocks;
    assert(blocks.append({{-16, 0}, {0, 0}}));
    assert(blocks.append({{16, 0}, {0, 0}}));
    const auto path = *MeasuredTrack::prepare(blocks.snapshot());
    constexpr TrackStop stops[]{{0, 0xffff0000}, {16, 0xff00ff00}, {32, 0xff0000ff}};
    constexpr double values[]{0, 32};
    const TrackGradient gradient{stops, values, TrackSampling::vertices, 0};
    std::array<std::uint8_t, 9 * 9 * 4> pixels{};
    const TrackTarget target{9, 9, pixels};
    mir_camera_snapshot view{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
    auto pixel = [&](int x, int y) {
        const auto p = pixels.data() + (y * 9 + x) * 4;
        return (unsigned(p[3]) << 24) | (p[0] << 16) | (p[1] << 8) | p[2];
    };
    assert(rasterTrack(path, view, 3, gradient, target));
    assert(pixel(0, 4) == 0xff40bf00 && pixel(4, 4) == 0xff00ff00 && pixel(8, 4) == 0xff00bf40);
    view.clockwise_degrees = 90;
    view.center.tile_x = 4;
    view.pixels_per_unit = 2;
    pixels.fill(0);
    assert(rasterTrack(path, view, 3, gradient, target));
    assert(pixel(4, 4) == 0xff00bf40 && pixel(4, 0) == 0xff00df20);

    constexpr double missing[]{0, NAN};
    pixels.fill(0);
    assert(rasterTrack(path, view, 3, {stops, missing, TrackSampling::vertices, 0x80ff0000}, target));
    assert(pixel(4, 0) == 0x80800000 && pixel(4, 8) == 0x80800000);
    constexpr TrackStop alpha[]{{0, 0x00ff0000}, {1, 0xff00ff00}};
    constexpr double constant[]{.5};
    pixels.fill(0);
    assert(rasterTrack(path, view, 3, {alpha, constant, TrackSampling::edges, 0}, target));
    assert(pixel(4, 0) == 0x80008000 && pixel(4, 8) == 0x80008000);
    const auto before = pixels;
    assert(!rasterTrack(path, view, 3, {alpha, constant, TrackSampling::vertices, 0}, target));
    constexpr TrackStop invalid[]{{1, 0}, {1, 1}};
    assert(!rasterTrack(path, view, 3, {invalid, values, TrackSampling::vertices, 0}, target));
    assert(before == pixels);
}
