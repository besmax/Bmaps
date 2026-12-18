/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/camera/plane.hpp>

#include <cmath>
#include <cstdlib>
#include <iostream>
#include <limits>

namespace {

using mir::LocalPoint;
using mir::PlaneAxis;
using mir::PlanePoint;
using mir::PlaneTransform;

#define CHECK(condition) do { if (!(condition)) { \
    std::cerr << __FILE__ << ':' << __LINE__ << " failed: " #condition "\n"; \
    std::abort(); \
} } while (false)

constexpr auto first = std::numeric_limits<std::int64_t>::min();
constexpr auto last = std::numeric_limits<std::int64_t>::max();
constexpr auto infinity = std::numeric_limits<double>::infinity();
constexpr auto nanValue = std::numeric_limits<double>::quiet_NaN();

void integerAddressingUsesAll63Bits() {
    CHECK(!mir::lastTileIndex(-1));
    CHECK(mir::lastTileIndex(0) == 0);
    CHECK(mir::lastTileIndex(53) == 9007199254740991LL);
    CHECK(mir::lastTileIndex(62) == 4611686018427387903LL);
    CHECK(mir::lastTileIndex(63) == last);
    CHECK(!mir::lastTileIndex(64));

    CHECK(mir::tileDifference(last, last - 1) == 1);
    CHECK(mir::tileDifference(first, first + 1) == -1);
    CHECK(mir::tileDifference(last, 0) == last);
    CHECK(mir::tileDifference(first, 0) == first);
    CHECK(mir::tileDifference(-1, last) == first);
    CHECK(!mir::tileDifference(last, -1));
    CHECK(!mir::tileDifference(0, first));
    CHECK(!mir::tileDifference(first, last));
    CHECK(!mir::tileDifference(last, first));
}

void rebaseBeforeNarrowingToGpuPixels() {
    const PlaneTransform view{{{last - 1, 0.99951171875}, {first + 1, 0.00048828125}}, 256};
    const PlanePoint target{{last, 0.00048828125}, {first, 0.99951171875}};
    const LocalPoint pixels{0.25, -0.25};
    CHECK(view.project(target) == pixels);
    CHECK(view.unproject(pixels) == target);
    const auto gpu = view.projectToGpu(target);
    CHECK(gpu && gpu->x == 0.25f && gpu->y == -0.25f);

    const PlaneTransform shifted{target, 256};
    const LocalPoint reverse{-0.25, 0.25};
    CHECK(shifted.project(view.origin) == reverse);
    CHECK(shifted.unproject(reverse) == view.origin);
}

void tinyStepsStaySmoothAcrossTheSeam() {
    const PlaneTransform view{{{last - 1, 1 - 0x1p-53}, {last, 0}}, 0x1p50};
    for (int step = 0; step <= 8; ++step) {
        const PlanePoint point{{last, step * 0x1p-54}, {last, step * 0x1p-54}};
        const LocalPoint pixels{0.125 + step / 16.0, step / 16.0};
        CHECK(view.project(point) == pixels);
        CHECK(view.unproject(pixels) == point);
    }
}

void displayScaleIsIndependentOfTileAddress() {
    const PlanePoint origin{{-3, 0.125}, {4, 0.875}};
    const PlanePoint target{{-5, 0.875}, {6, 0.25}};
    const PlaneTransform view{origin, 12.5};
    const LocalPoint pixels{-15.625, 17.1875};
    CHECK(view.project(target) == pixels);
    CHECK(view.unproject(pixels) == target);

    const PlaneTransform zoomed{origin, 25};
    const LocalPoint doubled{-31.25, 34.375};
    CHECK(zoomed.project(target) == doubled);
    CHECK(zoomed.unproject(doubled) == target);
    const PlanePoint negative{{-1, 0.75}, {-2, 0}};
    const PlaneTransform unit{{}, 1};
    CHECK(unit.unproject({-0x1p-60, 0}) == PlanePoint{});
    const PlaneTransform half{{{0, 0.49999999999999994}, {}}, 1};
    CHECK(half.unproject({-0.5, 0}) == PlanePoint{});
    CHECK(unit.unproject({-0.25, -2}) == negative);
}

void largeOffsetsKeepTheOriginFraction() {
    const PlaneTransform view{{{first, 0.375}, {last, 0.875}}, 2};
    const PlanePoint target{{first + (1LL << 60), 0.375}, {last - (1LL << 60), 0.875}};
    const LocalPoint pixels{0x1p61, -0x1p61};
    CHECK(view.project(target) == pixels);
    CHECK(view.unproject(pixels) == target);
    CHECK(!view.project({{last, 0}, {first, 0}}));
    CHECK(!view.project({{first, 0}, {first, 0}}));
    CHECK(!view.project({{first + (1LL << 60) + 1, 0.375}, view.origin.y}));
}

void rejectOverflowAndInvalidCoordinates() {
    const PlaneTransform edge{{{last, 0.75}, {first, 0.25}}, 4};
    CHECK(!edge.unproject({1, 0}));
    CHECK(!edge.unproject({0, -2}));
    CHECK(!edge.unproject({4, 0}));
    CHECK(!edge.unproject({0, -4}));
    const PlaneTransform unit{{}, 1};
    CHECK(!unit.unproject({0x1p63, 0}));
    CHECK(!unit.unproject({0, -0x1p64}));
    const PlanePoint minimum{{first, 0}, {}};
    CHECK(unit.unproject({-0x1p63, 0}) == minimum);
    for (double bad : {-0.25, 1.0, infinity, nanValue}) {
        const PlanePoint point{{}, {0, bad}};
        const PlaneTransform invalid{point, 1};
        CHECK(!unit.project(point));
        CHECK(!invalid.project({}));
        CHECK(!invalid.unproject({}));
    }
    for (double scale : {0.0, -1.0, infinity, nanValue}) {
        const PlaneTransform invalid{{}, scale};
        CHECK(!invalid.project({}));
        CHECK(!invalid.unproject({}));
    }
    CHECK(!unit.unproject({infinity, 0}));
    CHECK(!unit.unproject({0, nanValue}));
    const PlaneTransform huge{{}, std::numeric_limits<double>::max()};
    CHECK(!huge.project({{2, 0}, {}}));
    CHECK(huge.project({{}, {1, 0}}));
    CHECK(!huge.projectToGpu({{}, {1, 0}}));
}

} // namespace

int main() {
    integerAddressingUsesAll63Bits();
    rebaseBeforeNarrowingToGpuPixels();
    tinyStepsStaySmoothAcrossTheSeam();
    displayScaleIsIndependentOfTileAddress();
    largeOffsetsKeepTheOriginFraction();
    rejectOverflowAndInvalidCoordinates();
}
