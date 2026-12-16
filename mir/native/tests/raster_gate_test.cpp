/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "raster_gate_replay.hpp"

#include <array>
#include <cstdlib>
#include <iostream>

namespace {
using namespace mir;
using namespace raster_gate;
using enum TilePriority;

#define CHECK(...) do { if (!(__VA_ARGS__)) { \
    std::cerr << "line " << __LINE__ << ": " << #__VA_ARGS__ << '\n'; std::abort(); \
} } while (false)

void localImage(Replay& host) {
    auto matrix = TileMatrix::localImage(96, 64, 128, 128).value();
    auto keys = host.plan("local", 0, matrix, matrix.bounds(), matrix.bounds());
    CHECK(keys.size() == 1 && host.lastWork == 2);
    host.demand({{keys[0], Uncovered}});
    host.deliver(keys[0]);
    CHECK(host.pixel(keys[0], 75, 12) == Pixel{247, 212, 119, 255});
    CHECK(host.pixel(keys[0], 95, 63) == Pixel{77, 121, 71, 255});
    host.trim(0);
    CHECK(host.residentBytes() == 0);
}

void denseSeamAndOrder(Replay& host) {
    const auto matrix = TileMatrix::webMercator(1, 64, 64, false).value();
    const TileBounds strip{0, 0, 1, 0};
    auto base = host.plan("dense/grid", 1, matrix, strip, strip);
    auto tint = host.plan("dense/tint", 1, matrix, strip, strip);
    auto label = host.plan("dense/labels", 1, matrix, strip, strip);
    CHECK(base.size() == 2 && tint.size() == 2 && label.size() == 2 && host.lastWork == 3);
    for (int i = 0; i < 2; ++i) {
        host.demand({{label[i], Detail}, {base[i], Uncovered}, {tint[i], Detail}});
        host.deliver(base[i]);
        host.deliver(label[i]);
        host.deliver(tint[i]);
    }
    for (int x = 0; x < 128; ++x) {
        auto i = x / 64;
        auto sample = host.blend({{base[i], 1}, {tint[i], .5}}, x % 64, 22);
        const bool line = x % 20 == 0;
        const Pixel expected = x >= 48 && x < 80
            ? (line ? Pixel{31, 55, 79, 255} : Pixel{203, 227, 251, 255})
            : (line ? Pixel{20, 20, 20, 255} : Pixel{250, 250, 250, 255});
        CHECK(sample == expected);
    }
    CHECK(host.blend({{base[0], 1}, {tint[0], .5}, {label[0], 1}}, 58, 20)
          == Pixel{22, 22, 22, 255});
    CHECK(host.blend({{base[0], 1}, {label[0], 1}, {tint[0], .5}}, 58, 20)
          == Pixel{33, 57, 80, 255});
    CHECK(host.residentBytes() == 6 * 64 * 64 * 4);
    host.trim(0);
}

void sparseGestureAndPressure(Replay& host) {
    const auto low = TileMatrix::webMercator(8, 64, 64, false).value();
    const auto high = TileMatrix::webMercator(11, 64, 64, false).value();
    const TileBounds parentArea{128, 128, 129, 128};
    const TileBounds fineArea{1024, 1024, 1025, 1024};
    auto parent = host.plan("sparse/base", 8, low, {128,128,128,128}, parentArea).at(0);
    auto fine = host.plan("sparse/base", 11, high, {0,0,2047,2047}, fineArea);
    CHECK(fine.size() == 2 && host.lastWork <= 3);
    host.demand({{parent, Uncovered}, {fine[0], Detail}});
    host.deliver(parent);
    auto delayed = host.start();
    CHECK(delayed.read.key() == fine[0]);
    CHECK(host.pixel(fine[0], 8, 16) == Pixel{96,72,96,255});
    auto column = host.panOneTile(1024);
    CHECK(column == 1025);
    auto moved = host.plan("sparse/base", 11, high, {column,1024,column,1024}, fineArea);
    CHECK(moved.size() == 1 && moved[0] == fine[1]);
    host.demand({{moved[0], Uncovered}});
    CHECK(delayed.read.cancelled() && !host.canStart());
    CHECK(!host.finish(delayed));
    host.deliver(moved[0]);
    CHECK(host.pixel(fine[1], 8, 16) == Pixel{132,72,176,255});
    CHECK(host.pixel({"sparse/base",11,1026,1024}, 8, 16) == Pixel{0,0,0,0});
    CHECK(host.pixel(parent, 1, 2) == Pixel{96,72,96,255});
    host.trim(64 * 64 * 4);
    CHECK(host.residentBytes() == 64 * 64 * 4);
    CHECK(host.pixel(fine[1], 8, 16) == Pixel{96,72,96,255});
    CHECK(host.peakBytes() == 6 * 64 * 64 * 4);
    host.demand({{fine[0], Detail}});
    auto stale = host.start();
    host.changeSource(2);
    CHECK(!host.finish(stale));
    CHECK(host.pixel(fine[1], 8, 16) == Pixel{});
    host.changeSource(1);
    CHECK(host.pixel(fine[1], 8, 16) == Pixel{});
    host.demand({{parent, Uncovered}});
    host.deliver(parent);
    CHECK(host.pixel(fine[1], 8, 16) == Pixel{96,72,96,255});
}
}

int main() {
    const char* fixtures = std::getenv("MIR_FIXTURES");
    CHECK(fixtures && *fixtures);
    Replay host(fixtures);
    localImage(host);
    denseSeamAndOrder(host);
    sparseGestureAndPressure(host);
}
