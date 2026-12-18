/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/marker_quad.hpp>

#include <cassert>
#include <cmath>
#include <limits>
#include <numbers>

namespace {
using namespace mir;

constexpr SymbolBox slot{-17, -25, 23, 15};
constexpr AtlasRegion wide{7, 3, 10, 4, 32, 16};

void pointNear(LocalPoint actual, double x, double y) {
    assert(std::abs(actual.x - x) < 1e-12 && std::abs(actual.y - y) < 1e-12);
}

void aspectAndSampling() {
    for (auto mask : {MarkerMask::Square, MarkerMask::Rounded, MarkerMask::Circle}) {
        auto crop = MarkerClip::make(slot, mask, 8, MarkerAspect::Crop, wide).value();
        pointNear(crop.uv({-17, -25}), 10./32, 3.5/16);
        pointNear(crop.uv({23, 15}), 14./32, 6.5/16);
        pointNear(crop.uv({3, -5}), 12./32, 5./16);
        auto fit = MarkerClip::make(slot, mask, 8, MarkerAspect::Fit, wide).value();
        assert(fit.imageBox.left == -17 && fit.imageBox.right == 23);
        assert(fit.imageBox.top == -13 && fit.imageBox.bottom == 3);
        assert(fit.contains({3, -13}) && !fit.contains({3, 3}));
        pointNear(fit.uv({-17, -13}), 7.5/32, 3.5/16);
        pointNear(fit.uv({23, 3}), 16.5/32, 6.5/16);
        pointNear(fit.uv({-13, -9}), 8./32, 4./16);
    }
    auto portrait = MarkerClip::make(slot, MarkerMask::Square, 0, MarkerAspect::Crop,
                                     {1, 2, 1, 5, 8, 8}).value();
    pointNear(portrait.uv({23, -25}), 1.5/8, 4./8);
    pointNear(portrait.uv({-17, 15}), 1.5/8, 5./8);
    auto circle = MarkerClip::make({-30,-10,30,10}, MarkerMask::Circle, 0,
                                   MarkerAspect::Crop, wide).value();
    assert(circle.radius == 10 && circle.maskBox.left == -10 && circle.maskBox.right == 10);
}

void animatedCorner() {
    for (int step = 0; step <= 20; ++step) {
        const double radius = markerRadiusAt(0, 20, step / 20.);
        assert(radius == step);
        auto clip = MarkerClip::make(slot, MarkerMask::Rounded, radius, MarkerAspect::Crop, wide).value();
        assert(clip.contains({-16, -24}) == (step <= 3));
        assert(clip.contains({3, -25}) && !clip.contains({23, -5}));
        pointNear(clip.uv({3, -5}), 12./32, 5./16);
    }
    assert(markerRadiusAt(20, 0, .25) == 15);
}

void placedReference() {
    // Build the reference mask as two strips and four disks in a 40-unit square.
    // Forward-transform each probe independently of the picker's inverse transform.
    for (double degrees : {-90., 0., 37., 143.}) {
        const double radians = degrees * std::numbers::pi / 180;
        for (double scale : {.375, 2.75}) {
            PlacedSymbol placed{{}, slot, {123, 87}, std::cos(radians), std::sin(radians)};
            placed.symbol.pose = {scale, degrees, 1};
            for (auto aspect : {MarkerAspect::Crop, MarkerAspect::Fit}) {
                for (auto mask : {MarkerMask::Square, MarkerMask::Rounded, MarkerMask::Circle}) {
                    auto clip = MarkerClip::make(slot, mask, 8, aspect, wide).value();
                    const double r = mask == MarkerMask::Circle ? 20 : mask == MarkerMask::Rounded ? 8 : 0;
                    for (int row = -23; row <= 23; ++row) {
                        for (int col = -23; col <= 23; ++col) {
                            double x = col + .27, y = row + .39;
                            bool inside = std::abs(x) < 20 && std::abs(y) < 20 &&
                                (std::abs(x) < 20-r || std::abs(y) < 20-r);
                            for (double cx : {r-20, 20-r})
                                for (double cy : {r-20, 20-r})
                                    inside |= std::hypot(x-cx, y-cy) < r;
                            if (aspect == MarkerAspect::Fit) inside &= std::abs(y) < 8;
                            const LocalPoint screen{
                                123 + scale * ((x+3)*std::cos(radians) - (y-5)*std::sin(radians)),
                                87 + scale * ((x+3)*std::sin(radians) + (y-5)*std::cos(radians))};
                            assert(clip.hit(placed, screen) == inside);
                        }
                    }
                }
            }
        }
    }
}

void roundedCoordinates() {
    const SymbolBox bounds{0, 0, 4 + 0x1p-22 + 0x1p-49, 4};
    const auto fit = MarkerClip::make(bounds, MarkerMask::Square, 0, MarkerAspect::Fit,
                                      {0, 0, 4, 1, 4, 1}).value();
    PlacedSymbol placed{{}, bounds, {}, 1, 0};
    const auto quad = markerQuad(placed, fit, 1);
    assert(quad.local[1] == -quad.local[5]);
}

void faintMarker() {
    PlacedSymbol placed{{}, slot, {}, 1, 0};
    auto clip = MarkerClip::make(slot, MarkerMask::Square, 0, MarkerAspect::Crop, wide).value();
    placed.symbol.pose.alpha = .49 / 255;
    assert(!clip.hit(placed, {3, -5}));
    placed.symbol.pose.alpha = .5 / 255;
    assert(clip.hit(placed, {3, -5}));
}

void invalidInputs() {
    auto make = [](SymbolBox box, double radius, AtlasRegion atlas) {
        return MarkerClip::make(box, MarkerMask::Rounded, radius, MarkerAspect::Fit, atlas);
    };
    assert(!make({}, 0, wide));
    assert(!make(slot, std::numeric_limits<double>::quiet_NaN(), wide));
    assert(!make(slot, 3, {7, 0, std::numeric_limits<int>::max(), 1, 32, 1}));
    assert(!make(slot, 3, {0, 0, 0, 1, 1, 1}));
    auto clip = make(slot, 500, wide).value();
    assert(clip.radius == 20 && !clip.contains({NAN, 1}));
    PlacedSymbol placed{{}, slot, {}, 1, 0};
    placed.symbol.pose.alpha = 0;
    assert(!clip.hit(placed, {3, -5}));
    placed.symbol.pose = {0, 0, 1};
    assert(!clip.hit(placed, {0, 0}));
}
}

int main() {
    aspectAndSampling();
    animatedCorner();
    placedReference();
    roundedCoordinates();
    faintMarker();
    invalidInputs();
}
