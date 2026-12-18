/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/offline_scene.hpp"

#include <cassert>
#include <filesystem>
#include <fstream>

using namespace mir;
using namespace mir::mvt;

int main(int argc, char** argv) {
    assert(argc == 2);
    const auto path = std::filesystem::path(argv[1]) / "vector-test.pbf";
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
    assert(openOfflineTile(path, {}, 8.5, 256).status == TileStatus::unknown);
    OfflineLimits limits;
    limits.tile.maxEncodedBytes = 1;
    assert(openOfflineTile(path, style, 8.5, 256, limits).status == TileStatus::tooLarge);
    limits = {};
    limits.mesh.triangles = 2;
    const auto overflow = openOfflineTile(path, style, 8.5, 256, limits);
    assert(overflow.status == TileStatus::tooLarge && overflow.batches.empty());
    std::filesystem::remove(path);
    assert(openOfflineTile(path, style, 8.5, 256).status == TileStatus::unknown);
}
