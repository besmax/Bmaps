/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_raster.hpp>

#include <cassert>
#include <vector>

using namespace mir;

namespace {
constexpr mir_camera_snapshot view{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
using Image = std::array<std::uint8_t, 16 * 16 * 4>;

MeasuredTrack path(std::initializer_list<std::pair<int, int>> points) {
    TrackBlocks blocks;
    for (auto [x, y] : points) assert(blocks.append({{x, 0}, {y, 0}}));
    return *MeasuredTrack::prepare(blocks.snapshot());
}

void draw(Image& image, const MeasuredTrack& line, double width, std::uint32_t color) {
    assert(rasterTrack(line, view, width, color, {16, 16, image}));
}

int alpha(const Image& image, int x, int y) { return image[4 * (y * 16 + x) + 3]; }

void roundCapsAndThinLines() {
    Image image{};
    draw(image, path({{-4, 0}, {4, 0}}), 4, 0xffffffff);
    assert(alpha(image, 2, 7) > 200 && alpha(image, 2, 7) < 255);
    assert(alpha(image, 2, 6) > 0 && alpha(image, 2, 6) < 128);
    assert(alpha(image, 1, 7) == 0 && alpha(image, 13, 8) == alpha(image, 2, 7));
    image.fill(0);
    draw(image, path({{-100, 0}, {100, 0}}), 1, 0xffffffff);
    for (int x = 0; x < 16; ++x) {
        assert(alpha(image, x, 7) == 128 && alpha(image, x, 8) == 128);
        assert(alpha(image, x, 6) == 0);
    }
}

void joinsAndOrder() {
    Image one{}, many{};
    draw(one, path({{-6, 0}, {0, 0}, {0, 6}}), 4, 0x80ff0000);
    draw(many, path({{-6, 0}, {-2, 0}, {0, 0}, {0, 0}, {0, 6}, {0, 0}, {-6, 0}}), 4, 0x80ff0000);
    assert(one == many);
    assert(alpha(one, 7, 8) == 128);
    assert(alpha(one, 9, 6) > 0 && alpha(one, 9, 6) < 64);
    draw(one, path({{-6, 0}, {6, 0}}), 4, 0x800000ff);
    const auto offset = 4 * (8 * 16 + 7);
    assert(one[offset] == 64 && one[offset + 1] == 0 && one[offset + 2] == 128);
    assert(one[offset + 3] == 192);
}

void invalidTarget() {
    const auto line = path({{-4, 0}, {4, 0}});
    Image image{};
    assert(!rasterTrack(line, view, 1, 0xffffffff, {16, 17, image}));
    assert(!rasterTrack(line, view, 0, 0xffffffff, {16, 16, image}));
    assert(image == Image{});
}
}

int main() {
    roundCapsAndThinLines();
    joinsAndOrder();
    invalidTarget();
}
