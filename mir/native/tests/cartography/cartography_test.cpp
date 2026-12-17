/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/cartography/cartography.hpp>

#include <cmath>
#include <cstdlib>
#include <iostream>
#include <limits>

namespace {
using namespace mir;
#define CHECK(...) do { if (!(__VA_ARGS__)) { std::cerr << __LINE__ << " failed: " #__VA_ARGS__ << '\n'; std::abort(); } } while (false)

constexpr auto largest = std::numeric_limits<std::int64_t>::max();

void image() {
    const auto m = TileMatrix::localImage(513, 195, 256, 96).value();
    CHECK(m.bounds() == TileBounds{0, 0, 2, 2});
    CHECK(m.dimensions(1, 0) == TileDimensions{256, 96});
    CHECK(m.dimensions(2, 2) == TileDimensions{1, 3});
    CHECK(!m.address(-1, 0));
    CHECK(!m.dimensions(3, 0));
    const PlanePoint p{{2, 0.5 / 256}, {2, 2.25 / 96}};
    CHECK(m.forward({512.5, 194.25}) == p);
    CHECK(m.inverse(p) == LocalPoint{512.5, 194.25});
    CHECK(m.query(p) == TileAddress{2, 2});
    const auto edge = m.forward({513,195}).value();
    CHECK(!m.query(edge));
    CHECK(!m.inverse({{2, 0.5}, {0, 0}}));
    CHECK(!m.forward({513.5, 0}));
    CHECK(TileMatrix::localImage(largest, 1, 3, 2)->dimensions(largest / 3, 0) == TileDimensions{1, 1});
}

void addressing() {
    const auto m = TileMatrix::webMercator(3, 128, 256, true).value();
    CHECK(m.bounds() == TileBounds{0, 0, 7, 7});
    CHECK(m.coveredAddress(-9, 2, {6, 1, 7, 3}) == TileAddress{7, 2});
    CHECK(!m.coveredAddress(8, 2, {6, 1, 7, 3}));
    CHECK(!m.coveredAddress(1, 2, {0, 3, 1, 1}));
    CHECK(m.address(largest, 0) == TileAddress{7, 0});
    CHECK(m.address(-largest-1, 0) == TileAddress{0, 0});
    CHECK(!m.address(0, -1));
    CHECK(!m.address(0, 8));
    CHECK(m.query({{-1, 0.9}, {4, 0.5}}) == TileAddress{7, 4});
    CHECK(!TileMatrix::webMercator(3, 1, 1, false)->address(-1, 4));
    CHECK(m.forward({540, 90}) == PlanePoint{{0, 0}, {0, 0}});
    CHECK(m.forward({0, -90}) == PlanePoint{{4, 0}, {8, 0}});
    CHECK(m.inverse({{-2, 0}, {4, 0}}) == LocalPoint{90, 0});
}

// Independent high-precision spherical Mercator values for the doubles just
// inside the east seam and latitude cutoff. Compare split axes in tile units.
void geographicPrecision() {
    constexpr std::int64_t n = 1LL << 52;
    const auto m = TileMatrix::webMercator(52, 256, 256, true).value();
    constexpr double lon = 179.99999999999997, lat = 85.05112877980659;
    for (double sign : {-1., 1.}) {
        const LocalPoint input{sign * lon, sign * lat};
        const auto p = m.forward(input).value();
        CHECK(p.x.tile == (sign > 0 ? n-1 : 0));
        CHECK(p.y.tile == (sign > 0 ? 0 : n-1));
        CHECK(std::abs(p.x.fraction - (sign > 0 ? 1-16./45 : 16./45)) < 1e-14);
        CHECK(std::abs(p.y.fraction - (sign > 0 ? 0.4370549419830309 : 0.5629450580169691)) < 1e-13);
        CHECK(m.inverse(p) == input);
    }
    const auto p = m.forward({1e-15, 1e-15}).value();
    CHECK(p.x.tile == n/2 && p.y.tile == n/2-1);
    CHECK(std::abs(p.x.fraction - 0.012509998964918045) < 1e-14);
    CHECK(std::abs(p.y.fraction - 0.987490001035082) < 1e-14);
    CHECK(std::abs(m.inverse(p)->y - 1e-15) < 1e-29);
    const auto mid = TileMatrix::webMercator(2, 1, 1, false).value();
    const auto ref = mid.forward({-90, 66.51326044311186}).value();
    CHECK(ref.x == PlaneAxis{1, 0});
    CHECK(std::abs(ref.y.tile + ref.y.fraction - 1) < 1e-14);
}

void invalid() {
    CHECK(!TileMatrix::localImage(0, 3, 1, 1));
    CHECK(!TileMatrix::localImage(2, 3, -1, 1));
    CHECK(!TileMatrix::webMercator(-1, 2, 2, true));
    CHECK(!TileMatrix::webMercator(53, 2, 2, true));
    CHECK(!TileMatrix::webMercator(2, 2, 0, false));
    const auto m = TileMatrix::webMercator(0, 1, 1, false).value();
    CHECK(!m.forward({181, 0}));
    CHECK(!m.forward({0, -91}));
    for (double bad : {INFINITY, NAN}) {
        CHECK(!m.forward({bad, 0}));
        CHECK(!m.forward({0, bad}));
        CHECK(!m.inverse({{0, bad}, {0, 0}}));
    }
    CHECK(!m.inverse({{0, 0}, {1, 0.1}}));
    CHECK(!m.query({{0, -0.5}, {0, 0}}));
}
}

int main() {
    image();
    addressing();
    geographicPrecision();
    invalid();
}
