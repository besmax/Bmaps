/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/tile_plan.hpp>

#include <array>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <vector>

namespace {

using namespace mir;

#define CHECK(condition) do { if (!(condition)) { \
    std::cerr << __FILE__ << ':' << __LINE__ << " failed: " #condition "\n"; \
    std::abort(); \
} } while (false)

constexpr auto first = std::numeric_limits<std::int64_t>::min();
constexpr auto last = std::numeric_limits<std::int64_t>::max();
constexpr TilePlanLimits limits{32, 64};

void sparseLevelsRemainSelectable() {
    constexpr TileBounds z8[]{ {128, 128, 129, 128} };
    constexpr TileBounds z11[]{ {1024, 1024, 1025, 1024} };
    constexpr TileBounds z14[]{ {8192, 8192, 8193, 8192} };
    constexpr TileBounds z17[]{ {65536, 65536, 65537, 65536} };
    const TileLevelView levels[]{
        {17, *TileMatrix::webMercator(17, 512, 256, false), {65537, 65536, 65538, 65536}, z17},
        {8, *TileMatrix::webMercator(8, 64, 64, false), {127, 128, 128, 128}, z8},
        {14, *TileMatrix::webMercator(14, 256, 256, false), z14[0], z14},
        {11, *TileMatrix::webMercator(11, 128, 128, false), z11[0], z11},
    };
    const auto under = planVisibleTiles(levels, -5, {}, limits);
    CHECK(under && under->level == 8 && under->tiles.size() == 1);
    CHECK(under->tiles[0].raw.x == 128 && under->tiles[0].dimensions.width == 64);
    const auto over = planVisibleTiles(levels, 63, {}, limits);
    CHECK(over && over->level == 17 && over->tiles.size() == 1);
    CHECK(over->tiles[0].canonical.x == 65537 && over->tiles[0].canonical.y == 65536);
    CHECK(over->tiles[0].dimensions.width == 512 && over->tiles[0].dimensions.height == 256);
    CHECK(planVisibleTiles(levels, 12.49, {}, limits)->level == 11);
    CHECK(planVisibleTiles(levels, 12.5, {}, limits)->level == 14);
    const auto forced = planVisibleTiles(levels, 17, 11, {1, 8});
    CHECK(forced && forced->level == 11 && forced->truncated && forced->tiles.size() == 1);
    CHECK(forced->tiles[0].raw.x == 1024);
    CHECK(!planVisibleTiles(levels, 12, 12, limits));
    CHECK(planVisibleTiles(levels, 17, 8, limits)->level == 8);
}

void localEdgesAndOverlaps() {
    const auto image = *TileMatrix::localImage(515, 133, 256, 128);
    constexpr TileBounds coverage[]{{1, 1, 2, 1}, {2, 0, 2, 1}};
    const TileLevelView levels[]{{0, image, {first, first, last, last}, coverage}};
    const auto plan = planVisibleTiles(levels, 0, {}, {3, 6});
    CHECK(plan && !plan->truncated && plan->tiles.size() == 3 && plan->work == 6);
    const auto& edge = plan->tiles[1];
    CHECK(edge.raw.x == 2 && edge.raw.y == 1 && edge.canonical.x == 2 && edge.canonical.y == 1);
    CHECK(edge.dimensions.width == 3 && edge.dimensions.height == 5);
    CHECK(plan->tiles[0].dimensions.width == 256 && plan->tiles[0].dimensions.height == 5);
    CHECK(plan->tiles[2].dimensions.width == 3 && plan->tiles[2].dimensions.height == 128);
}

void dateLineKeepsEachRawPlacement() {
    constexpr TileBounds coverage[]{{3, 1, 3, 1}, {0, 1, 0, 1}};
    TileLevelView levels[]{{2, *TileMatrix::webMercator(2, 64, 64, true), {-1, -8, 4, 9}, coverage}};
    const auto plan = planVisibleTiles(levels, 2, {}, {4, 6});
    CHECK(plan && !plan->truncated && plan->tiles.size() == 4 && plan->work == 6);
    constexpr std::array raw{-1, 3, 0, 4};
    constexpr std::array canonical{3, 3, 0, 0};
    for (std::size_t i = 0; i < raw.size(); ++i) {
        const auto& tile = plan->tiles[i];
        CHECK(tile.raw.x == raw[i] && tile.canonical.x == canonical[i]);
        CHECK(tile.raw.y == 1 && tile.canonical.y == 1);
    }
    levels[0].matrix = *TileMatrix::webMercator(2, 64, 64, false);
    const auto clipped = planVisibleTiles(levels, 2, {}, limits);
    CHECK(clipped && clipped->tiles.size() == 2);
    CHECK(clipped->tiles[0].raw.x == 3 && clipped->tiles[1].raw.x == 0);
}

void boundsApplyEvenWhenNoTilesAreEmitted() {
    const auto matrix = *TileMatrix::webMercator(52, 256, 256, true);
    constexpr auto side = std::int64_t{1} << 52;
    const std::vector<TileBounds> misses(10000, {1, 0, 1, side - 1});
    TileLevelView levels[]{{52, matrix, {0, 0, 0, side - 1}, misses}};
    const auto partial = planVisibleTiles(levels, 52, {}, {5, 7});
    CHECK(partial && partial->tiles.empty() && partial->work == 7 && partial->truncated);
    constexpr TileBounds sparse[]{{side - 1, side - 1, side - 1, side - 1}};
    levels[0].coverage = sparse;
    levels[0].visible = {0, 0, side - 1, side - 1};
    const auto direct = planVisibleTiles(levels, 52, {}, {1, 2});
    CHECK(direct && !direct->truncated && direct->tiles.size() == 1 && direct->work == 2);
    CHECK(direct->tiles[0].raw.x == side - 1 && direct->tiles[0].raw.y == side - 1);

    levels[0].visible = {first, first, last, last};
    const auto copies = planVisibleTiles(levels, 52, {}, {32, 4});
    CHECK(copies && copies->truncated && copies->work == 4 && copies->tiles.size() == 3);
    CHECK(copies->tiles[0].raw.x == first + side - 1);
    CHECK(copies->tiles[2].raw.x == first + 3 * side - 1);
    levels[0].visible = {last - 1, side - 1, last, side - 1};
    const auto end = planVisibleTiles(levels, 52, {}, limits);
    CHECK(end && !end->truncated && end->tiles.size() == 1 && end->tiles[0].raw.x == last);
}

void repeatedWorldsAndDenseRowsStopAtTheBudget() {
    constexpr TileBounds single[]{{0, 0, 0, 0}};
    TileLevelView levels[]{{0, *TileMatrix::webMercator(0, 1, 1, true), {first, 0, last, 0}, single}};
    const auto copies = planVisibleTiles(levels, 0, {}, {2, 100});
    CHECK(copies && copies->truncated && copies->tiles.size() == 2 && copies->work <= 4);
    CHECK(copies->tiles[0].raw.x == first && copies->tiles[1].raw.x == first + 1);
    const auto dense = *TileMatrix::localImage(last, last, 1, 1);
    const TileBounds full[]{dense.bounds()};
    levels[0] = {63, dense, {last - 2, 0, last, last}, full};
    const auto rows = planVisibleTiles(levels, 63, {}, {9, 4});
    CHECK(rows && rows->truncated && rows->tiles.size() == 3 && rows->work == 4);
    CHECK(rows->tiles[2].raw.x == last - 2 && rows->tiles[2].raw.y == 2);
    const auto none = planVisibleTiles(levels, 63, {}, {9, 0});
    CHECK(none && none->truncated && none->work == 0 && none->tiles.empty());
}

void rejectAmbiguousOrInvalidInputs() {
    const auto matrix = *TileMatrix::webMercator(1, 128, 128, true);
    constexpr TileBounds invalid[]{{-1, 0, 1, 1}};
    const TileLevelView view{1, matrix, matrix.bounds(), {}};
    const TileLevelView duplicate[]{view, view};
    CHECK(!planVisibleTiles(duplicate, 1, {}, limits));
    CHECK(!planVisibleTiles({}, 1, {}, limits));
    TileLevelView levels[]{view};
    CHECK(!planVisibleTiles(levels, std::numeric_limits<double>::quiet_NaN(), {}, limits));
    const auto empty = planVisibleTiles(levels, 1, {}, limits);
    CHECK(empty && empty->tiles.empty() && !empty->truncated);
    levels[0].coverage = invalid;
    CHECK(!planVisibleTiles(levels, 1, {}, limits));
    levels[0] = view;
    levels[0].visible = {2, 0, 1, 1};
    CHECK(!planVisibleTiles(levels, 1, {}, limits));
    levels[0] = view;
    levels[0].level = 64;
    CHECK(!planVisibleTiles(levels, 1, {}, limits));
}

} // namespace

int main() {
    sparseLevelsRemainSelectable();
    localEdgesAndOverlaps();
    dateLineKeepsEachRawPlacement();
    boundsApplyEvenWhenNoTilesAreEmitted();
    repeatedWorldsAndDenseRowsStopAtTheBudget();
    rejectAmbiguousOrInvalidInputs();
}
