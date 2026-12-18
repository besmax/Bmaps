/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/tile_fallback.hpp>

#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <vector>

namespace {

using namespace mir;

#define CHECK(condition) do { if (!(condition)) { \
    std::fprintf(stderr, "line %d: %s\n", __LINE__, #condition); std::abort(); \
} } while (false)

constexpr std::int64_t world = 1LL << 52;
constexpr std::int64_t unit = world / 16;
constexpr std::uint64_t revision = 7;

const TileKey root{"base", 0, 0, 0};
const TileKey parent{"base", 1, 1, 0};
const TileKey target{"base", 2, 2, 1};
const TileKey child{"base", 3, 4, 2};
const TileKey grandchild{"base", 4, 8, 4};
const TileKey sibling{"base", 4, 11, 7};
const FallbackRect extent{8 * unit, 4 * unit, 12 * unit, 8 * unit};

void exactWinsEvenWhenTransparent() {
    const std::vector<TileRegion> coverage{{root}, {target}, {child}};
    for (bool transparent : {false, true}) {
        const std::vector<ReadyTile> ready{{child, revision}, {root, revision},
                                           {target, revision, transparent}};
        const auto plan = planTileFallback({target}, revision, coverage, ready);
        CHECK(plan && plan->size() == 1);
        CHECK(plan->front().key == target && plan->front().clip == extent);
        CHECK(plan->front().transparent == transparent);
    }
}

void readyOnlyAndExplicitCoverage() {
    const TileKey foreign{"other", 2, 2, 1};
    const TileKey adjacent{"base", 2, 3, 1};
    const std::vector<TileRegion> coverage{{target}, {foreign}, {adjacent}, {root}};
    const std::vector<ReadyTile> ready{{target, revision - 1}, {parent, revision},
                                       {foreign, revision}, {adjacent, revision},
                                       {child, revision}, {root, revision + 1}};
    CHECK(planTileFallback({target}, revision, coverage, {})->empty());
    CHECK(planTileFallback({target}, revision, coverage, ready)->empty());
    const std::vector<ReadyTile> all{{target, revision}, {root, revision}, {child, revision}};
    const std::vector<TileRegion> gap{{root}, {child}};
    CHECK(planTileFallback({target}, revision, gap, all)->empty());
    CHECK(planTileFallback({target}, revision, {}, all)->empty());
}

// Compare every cell with a hand-authored map. All boundaries must lie on
// the grid, so this also rules out thin overlaps between sample locations.
void checkGrid(const std::vector<TileFragment>& plan, std::array<const char*, 4> expected) {
    std::array<std::array<char, 4>, 4> actual{};
    for (const auto& fragment : plan) {
        const auto [left, top, right, bottom] = fragment.clip;
        CHECK(left >= extent.left && top >= extent.top);
        CHECK(right <= extent.right && bottom <= extent.bottom);
        CHECK(left < right && top < bottom);
        CHECK(left % unit == 0 && top % unit == 0 && right % unit == 0 && bottom % unit == 0);
        const auto& key = fragment.key;
        const char code = key == root ? 'R' : key == parent ? 'P' : key == child ? 'T' :
                          key == grandchild ? 'G' : key == sibling ? 'S' : '?';
        CHECK(code != '?' && fragment.transparent == (code == 'T'));
        for (auto y = top / unit; y < bottom / unit; ++y) {
            for (auto x = left / unit; x < right / unit; ++x) {
                auto& cell = actual[y - 4][x - 8];
                CHECK(cell == 0);
                cell = code;
            }
        }
    }
    for (int y = 0; y < 4; ++y) {
        for (int x = 0; x < 4; ++x) {
            CHECK((actual[y][x] ? actual[y][x] : '.') == expected[y][x]);
        }
    }
}

void cachedDescendantsThenNearestAncestors() {
    std::vector<TileRegion> coverage{
        {root}, {target}, {child}, {grandchild}, {sibling},
        {parent, {0, 0, 11 * unit, world}}
    };
    std::vector<ReadyTile> ready{{root, revision}, {grandchild, revision}, {parent, revision},
                                 {sibling, revision}, {child, revision, true}};
    for (int pass = 0; pass < 2; ++pass) {
        const auto plan = planTileFallback({target}, revision, coverage, ready);
        CHECK(plan);
        checkGrid(*plan, {"TTPR", "TTPR", "PPPR", "PPPS"});
        std::reverse(coverage.begin(), coverage.end());
        std::reverse(ready.begin(), ready.end());
    }
    const std::array partial{ReadyTile{grandchild, revision}, ReadyTile{sibling, revision}};
    const auto plan = planTileFallback({target}, revision, coverage, partial);
    CHECK(plan);
    checkGrid(*plan, {"G...", "....", "....", "...S"});
}

void sparseClipsKeepSourceHoles() {
    const std::vector<TileRegion> coverage{
        {target, {0, 0, 9 * unit, world}},
        {target, {10 * unit, 0, world, world}},
        {target, {10 * unit, 0, 11 * unit, world}},
        {root, {0, 0, world, 7 * unit}},
        {child, {0, 5 * unit, world, world}},
        {sibling}
    };
    const std::vector<ReadyTile> ready{{root, revision}, {child, revision, true}, {sibling, revision}};
    const TileRegion visible{target, {0, 5 * unit, world, world}};
    const auto plan = planTileFallback(visible, revision, coverage, ready);
    CHECK(plan);
    checkGrid(*plan, {"....", "T.RR", "R.RR", "...S"});
}

void level52AtTheWorldEdge() {
    const TileKey last{"base", 52, world - 1, world - 1};
    const FallbackRect corner{world - 1, world - 1, world, world};
    const std::vector<TileRegion> coverage{{root}, {last}};
    const std::array ancestor{ReadyTile{root, revision}};
    const auto up = planTileFallback({last}, revision, coverage, ancestor);
    CHECK(up && up->size() == 1 && up->front().key == root && up->front().clip == corner);
    const std::array descendant{ReadyTile{last, revision}};
    const auto down = planTileFallback({root}, revision, coverage, descendant);
    CHECK(down && down->size() == 1 && down->front().key == last && down->front().clip == corner);
    const FallbackRect narrow{world - 3, world - 5, world - 1, world};
    CHECK(planTileFallback({root, narrow}, revision, coverage, descendant)->empty());
    const auto clipped = planTileFallback({root, narrow}, revision, coverage, ancestor);
    CHECK(clipped && clipped->size() == 1 && clipped->front().clip == narrow);
}

void crossingCoverage() {
    std::vector<TileRegion> strips;
    for (int i = 0; i < 80; i += 2) strips.push_back({root, {i, 0, i+1, 80}});
    for (int i = 0; i < 80; i += 2) strips.push_back({root, {0, i, 80, i+1}});
    const std::array exact{ReadyTile{root, revision, true}};
    CHECK(!planTileFallback({root}, revision, strips, exact, {.maxFragments = 100}));
    auto plan = planTileFallback({root}, revision, strips, exact, {.maxFragments = 2000});
    CHECK(plan && plan->size() <= 2000);
    int visits[80][80]{};
    for (const auto& fragment : *plan) {
        CHECK(fragment.transparent && fragment.key == root);
        const auto [l,t,r,b] = fragment.clip;
        CHECK(l >= 0 && t >= 0 && r <= 80 && b <= 80);
        for (auto y = t; y < b; ++y)
            for (auto x = l; x < r; ++x) ++visits[y][x];
    }
    for (int y = 0; y < 80; ++y)
        for (int x = 0; x < 80; ++x) CHECK(visits[y][x] == (x % 2 == 0 || y % 2 == 0));
}

void invalidAddressesAndWorkLimits() {
    const std::vector<TileRegion> coverage{{root}, {child}, {target}};
    const std::vector<ReadyTile> ready{{root, revision}, {child, revision, true}};
    for (const TileKey& invalid : std::vector<TileKey>{
             {"base", -1, 0, 0}, {"base", 53, 0, 0}, {"base", 0, 1, 0},
             {"base", 52, 0, world}, {"base", 2, -1, 0},
             {"base", 1, 0, std::numeric_limits<std::int64_t>::max()}}) {
        CHECK(!planTileFallback({invalid}, revision, coverage, ready));
        const std::vector<TileRegion> sources{{root}, {invalid}};
        const std::array cached{ReadyTile{invalid, revision}};
        CHECK(planTileFallback({root}, revision, sources, cached)->empty());
    }
    CHECK(!planTileFallback({target}, revision, coverage, ready, {.maxCoverage = 2}));
    CHECK(!planTileFallback({target}, revision, coverage, ready, {.maxReady = 1}));
    CHECK(!planTileFallback({target}, revision, coverage, ready, {.maxFragments = 1}));
    const auto plan = planTileFallback({target}, revision, coverage, ready, {3, 2, 3});
    CHECK(plan && plan->size() == 3);
    checkGrid(*plan, {"TTRR", "TTRR", "RRRR", "RRRR"});
}

} // namespace

int main() {
    exactWinsEvenWhenTransparent();
    readyOnlyAndExplicitCoverage();
    cachedDescendantsThenNearestAncestors();
    sparseClipsKeepSourceHoles();
    level52AtTheWorldEdge();
    crossingCoverage();
    invalidAddressesAndWorkLimits();
}
