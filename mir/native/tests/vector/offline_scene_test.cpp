/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/offline_scene.hpp"
#include "vector/hybrid_frame.hpp"

#include <cassert>
#include <filesystem>
#include <fstream>

using namespace mir;
using namespace mir::mvt;

int main(int argc, char** argv) {
    assert(argc == 2);
    std::filesystem::path directory;
    for (int i = 0; i < 128; ++i) {
        auto candidate = std::filesystem::path(argv[1]) / ("vector-fixture-" + std::to_string(i));
        if (std::filesystem::create_directory(candidate)) {
            directory = candidate;
            break;
        }
    }
    assert(!directory.empty());
    const auto path = directory / "vector-test.pbf";
    assert(!std::filesystem::exists(path));
    const std::uint8_t raw[]{
        26, 19, 120, 2, 10, 1, 'r', 40, 16, 18, 10, 24, 2, 34, 6, 9, 0, 16, 10, 32, 0,
        26, 24, 120, 2, 10, 1, 'p', 40, 16, 18, 15, 24, 3, 34, 11, 9, 0, 0, 26, 32, 0, 0, 32, 31, 0, 15
    };
    std::ofstream(path, std::ios::binary).write(reinterpret_cast<const char*>(raw), sizeof(raw));
    StyleRule water;
    water.type = "fill";
    water.sourceLayer = "p";
    water.id = "water";
    water.color = 0xff2288aa;
    auto road = water;
    road.id = "road";
    road.type = "line";
    road.sourceLayer = "r";
    road.width = 3;
    road.color = 0xffeeaa44;
    const StyleRule style[]{water, road};
    const auto scene = openOfflineTile(path, style, 8.5, 256);
    assert(scene.status == TileStatus::ok && scene.batches.size() == 2);
    assert(scene.batches[0].color == water.color && scene.batches[1].color == road.color);
    assert(scene.batches[0].mesh.pick({128, 128}) == 1);
    assert(scene.batches[1].mesh.pick({128, 128}) == 2);
    assert(!scene.batches[1].mesh.pick({128, 100}));
    const PaintSlot colors[]{{water.color, 12}, {road.color, 13}};
    const mir_raster_quad aerial{8, {0,0, 256,0, 256,256, 0,256}, {0,0, 1,0, 1,1, 0,1}, 255};
    for (int step = 0; step < 100; ++step) {
        HybridFrame frame(1024);
        const double x = step - 50;
        assert(frame.image(aerial));
        assert(!frame.layer(scene, std::span(colors).first(1), {}, 1, 10));
        assert(frame.quads().size() == 1);
        assert(frame.layer(scene, colors, {{x, 0}, 1, 0}, .5, 10));
        assert(frame.quads()[1].slot == 12 && frame.quads().back().slot == 13);
        assert(frame.quads().back().opacity == 128);
        assert(frame.pick({x+128, 128}) == 12);
        assert(frame.pick({x+128, 96}) == 11);
        assert(frame.layer(scene, colors, {{x, 0}, 1, 0}, .5, 20));
        assert(frame.pick({x+128, 128}) == 22);
        const auto count = frame.quads().size();
        assert(!frame.layer(scene, colors, {}, 1, UINT64_MAX));
        assert(frame.quads().size() == count);
    }
    assert(openOfflineTile(path, {}, 8.5, 256).status == TileStatus::unknown);
    assert(openOfflineTile(path, style, 8.5, 0).status == TileStatus::corrupt);
    OfflineLimits exact;
    exact.work = 5;
    assert(openOfflineTile(path, style, 8.5, 256, exact).status == TileStatus::tooLarge);
    OfflineLimits limits;
    limits.tile.maxEncodedBytes = 1;
    assert(openOfflineTile(path, style, 8.5, 256, limits).status == TileStatus::tooLarge);
    limits = {};
    limits.mesh.triangles = 2;
    const auto overflow = openOfflineTile(path, style, 8.5, 256, limits);
    assert(overflow.status == TileStatus::tooLarge && overflow.batches.empty());
    std::filesystem::remove(path);
    std::filesystem::remove(directory);
    assert(openOfflineTile(path, style, 8.5, 256).status == TileStatus::unknown);
}
