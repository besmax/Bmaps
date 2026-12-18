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

#define CHECK(...) do { if (!(__VA_ARGS__)) { std::cerr << __LINE__ << " failed: " #__VA_ARGS__ << '\n'; std::abort(); } } while (false)

int main() {
    using namespace mir;
    constexpr double limit = 85.0511287798066;
    const auto world = TileMatrix::webMercator(3, 256, 256, false).value();
    CHECK(world.tileAt({180, -limit}) == TileAddress{7, 7});
    CHECK(world.tileAt({-180, limit}) == TileAddress{0, 0});
    CHECK(world.tileAt({0, 0}) == TileAddress{4, 4});
    CHECK(!world.tileAt({0, std::nextafter(limit, 90.)}));
    CHECK(!world.tileAt({std::nextafter(180., 181.), 0}));
    const auto wrap = TileMatrix::webMercator(3, 256, 256, true).value();
    CHECK(wrap.tileAt({180, -limit}) == TileAddress{0, 7});
    CHECK(wrap.tileAt({540, -limit}) == TileAddress{0, 7});
    CHECK(!wrap.tileAt({0, -90}));
    CHECK(!TileMatrix::localImage(20, 20, 5, 5)->tileAt({1, 1}));

    const auto deep = TileMatrix::webMercator(52, 256, 256, false).value();
    // Exact rational tile longitude is (180 + 87) * 2^52 / 360.
    const auto x = deep.forward({87, 0})->x;
    CHECK(x.tile == 3340169723633117 && std::abs(x.fraction - 13./15) < 1e-14);
}
