/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/tile_border.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <vector>

namespace {

using namespace mir;
using Bytes = std::vector<std::uint8_t>;

#define CHECK(expr) do { if (!(expr)) { std::cerr << __LINE__ << " failed: " #expr << '\n'; std::abort(); } } while (false)

// A grid over translucent paper with a pixel-font H across both seams.
Bytes atlas() {
    Bytes out;
    for (int y = 0; y < 9; ++y) {
        for (int x = 0; x < 13; ++x) {
            const bool label = (y >= 2 && y <= 7) &&
                (x == 5 || x == 9 || (y == 5 && x > 5 && x < 9));
            if (label) out.insert(out.end(), {172, 28, 16, 192});
            else if (x % 3 == 0 || y % 4 == 0) out.insert(out.end(), {0, 64, 96, 128});
            else out.insert(out.end(), {16, 24, 32, 48});
        }
    }
    return out;
}

double linearSample(RgbaTileView tile, double x, double y, int channel) {
    // Texel boundaries are integers, centers are half-integers.
    x -= 0.5;
    y -= 0.5;
    const int left = static_cast<int>(std::floor(x));
    const int top = static_cast<int>(std::floor(y));
    auto pixel = [&](int px, int py) {
        return tile.rgba[(std::clamp(py, 0, tile.height - 1) * tile.width +
                          std::clamp(px, 0, tile.width - 1)) * 4 + channel];
    };
    return std::lerp(std::lerp(pixel(left, top), pixel(left + 1, top), x - left),
                     std::lerp(pixel(left, top + 1), pixel(left + 1, top + 1), x - left), y - top);
}

void rotatedAtlas() {
    const auto source = atlas();
    std::array<Bytes, 4> storage;
    std::array<RgbaTileView, 4> tiles{};
    for (int i = 0; i < 4; ++i) {
        const int ox = i % 2 * 7, oy = i / 2 * 5;
        const int w = std::min(7, 13 - ox), h = std::min(5, 9 - oy);
        for (int y = oy; y < oy + h; ++y) {
            auto row = source.begin() + (y * 13 + ox) * 4;
            storage[i].insert(storage[i].end(), row, row + w * 4);
        }
        tiles[i] = {w, h, storage[i]};
    }

    int junctionSamples = 0;
    for (int i = 0; i < 4; ++i) {
        TileNeighbors n{};
        (i % 2 ? n.left : n.right) = tiles[i ^ 1];
        (i / 2 ? n.top : n.bottom) = tiles[i ^ 2];
        if (i == 0) n.bottomRight = tiles[3];
        if (i == 1) n.bottomLeft = tiles[2];
        if (i == 2) n.topRight = tiles[1];
        if (i == 3) n.topLeft = tiles[0];
        auto b = makeTileBorder(tiles[i], n);
        CHECK(b);
        CHECK(b->width == tiles[i].width + 2 && b->height == tiles[i].height + 2);
        CHECK(b->rgba.size() == b->width * b->height * 4);
        for (int sy = -30; sy <= 30; ++sy) {
            for (int sx = -30; sx <= 30; ++sx) {
                const double x = 7.13 + (sx * std::cos(.37) - sy * std::sin(.37)) / 3.75;
                const double y = 4.82 + (sx * std::sin(.37) + sy * std::cos(.37)) / 3.75;
                const double tx = (x - (i % 2) * 7) / tiles[i].width;
                const double ty = (y - (i / 2) * 5) / tiles[i].height;
                if (tx < 0 || tx >= 1 || ty < 0 || ty >= 1) continue;
                if (std::abs(x - 7) < .5 && std::abs(y - 5) < .5) ++junctionSamples;
                const double u = std::lerp(double(b->u0), double(b->u1), tx);
                const double v = std::lerp(double(b->v0), double(b->v1), ty);
                for (int c = 0; c < 4; ++c) {
                    auto got = linearSample({b->width, b->height, b->rgba},
                                            u * b->width, v * b->height, c);
                    CHECK(std::abs(got - linearSample({13, 9, source}, x, y, c)) < .0001);
                }
            }
        }
    }
    CHECK(junctionSamples >= 10);
}

void extrusionAndInvalidInput() {
    const Bytes row{1,2,3,4, 5,6,7,8};
    auto b = makeTileBorder({2, 1, row});
    CHECK(b && b->rgba.size() == 48);
    for (int i = 0; i < 12; ++i)
        for (int c = 0; c < 4; ++c)
            CHECK(b->rgba[4*i+c] == row[(i % 4 >= 2 ? 4 : 0) + c]);
    CHECK(!makeTileBorder({0, 1, {}}));
    CHECK(!makeTileBorder({2, 2, row}));
    CHECK(!makeTileBorder({std::numeric_limits<int>::max(), 1, row}));
    TileNeighbors n{};
    n.left = {1, 2, row};
    CHECK(!makeTileBorder({2, 1, row}, n));
}

} // namespace

int main() {
    rotatedAtlas();
    extrusionAndInvalidInput();
}
