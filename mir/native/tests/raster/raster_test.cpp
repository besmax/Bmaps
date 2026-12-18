/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/raster.hpp>

#include <array>
#include <cstdint>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <span>

namespace {

#define CHECK(condition) do { if (!(condition)) { \
    std::cerr << __FILE__ << ':' << __LINE__ << " failed: " #condition "\n"; \
    std::abort(); \
} } while (false)

using Pixel = std::array<std::uint8_t, 4>;
using mir::RasterLayer;

constexpr Pixel red{255, 0, 0, 255};
constexpr Pixel blue{0, 0, 255, 255};
constexpr Pixel clearGreen{0, 255, 0, 0};

void uploadPixelsBeforeOpacity() {
    constexpr std::array<std::uint8_t, 12> oldPixels{
        255, 0, 0, 255, 0, 255, 0, 0, 255, 128, 64, 128};
    constexpr std::array<std::uint8_t, 12> newPixels{
        0, 0, 255, 255, 255, 0, 0, 128, 0, 255, 0, 64};
    std::array<std::uint8_t, 12> output{};
    CHECK(mir::mixRasterRgba8(oldPixels, newPixels, 0, output));
    CHECK((output == decltype(output){255, 0, 0, 255, 0, 0, 0, 0, 128, 64, 32, 128}));
    CHECK(mir::mixRasterRgba8(oldPixels, newPixels, 0.5, output));
    CHECK((output == decltype(output){128, 0, 128, 255, 64, 0, 0, 64, 64, 64, 16, 96}));
    CHECK(mir::mixRasterRgba8(oldPixels, newPixels, 1, output));
    CHECK((output == decltype(output){0, 0, 255, 255, 128, 0, 0, 128, 0, 64, 0, 64}));
    auto inPlace = newPixels;
    CHECK(mir::mixRasterRgba8(oldPixels, inPlace, 1, inPlace));
    CHECK(inPlace == output);
}

void layerOrderAndVisibility() {
    Pixel output = red;
    CHECK(mir::compositeRasterRgba8({}, output));
    CHECK(output == Pixel{});
    std::array layers{
        RasterLayer{blue, blue, 0, 0.5},
        RasterLayer{red, red, 1, 0.5},
        RasterLayer{blue, red, 0.5, 1, false},
        RasterLayer{red, blue, 1, 0},
        RasterLayer{clearGreen, clearGreen}
    };
    CHECK(mir::compositeRasterRgba8(layers, output));
    CHECK((output == Pixel{128, 0, 64, 191}));
    layers[0].visible = false;
    CHECK(mir::compositeRasterRgba8(layers, output));
    CHECK((output == Pixel{128, 0, 0, 128}));
    layers[1].visible = false;
    CHECK(mir::compositeRasterRgba8(layers, output));
    CHECK(output == Pixel{});
    layers[2].visible = true;
    layers[2].opacity = 0.75;
    CHECK(mir::compositeRasterRgba8(layers, output));
    CHECK((output == Pixel{96, 0, 96, 191}));
}

struct Sample {
    Pixel oldPixel, newPixel;
    unsigned step, eighths;

    RasterLayer layer() const {
        return {oldPixel, newPixel, step / 256.0, eighths / 8.0};
    }
};

// Exact coverage in units of 1/(255 * 256 * 8). Count the front contributions
// first, then the back contributions through the uncovered area. Two layers
// need at most 255 * denominator^2 units per channel, well within uint64_t.
Pixel oracle(const Sample& front, const Sample& back) {
    constexpr std::uint64_t denominator = 255 * 256 * 8;
    std::uint64_t uncovered = denominator;
    std::array<std::uint64_t, 4> totals{};
    for (const Sample* sample : {&front, &back}) {
        const auto oldWeight = sample->oldPixel[3] * (256 - sample->step) * sample->eighths;
        const auto newWeight = sample->newPixel[3] * sample->step * sample->eighths;
        for (int c = 0; c < 4; ++c) {
            const auto oldValue = c == 3 ? 255 : sample->oldPixel[c];
            const auto newValue = c == 3 ? 255 : sample->newPixel[c];
            totals[c] += uncovered * (oldWeight * oldValue + newWeight * newValue);
        }
        uncovered -= oldWeight + newWeight;
    }
    Pixel result{};
    constexpr auto area = denominator * denominator;
    for (int c = 0; c < 4; ++c) {
        result[c] = static_cast<std::uint8_t>((totals[c] + area / 2) / area);
    }
    return result;
}

void checkOrder(const Sample& back, const Sample& front) {
    const std::array layers{back.layer(), front.layer()};
    Pixel output{};
    CHECK(mir::compositeRasterRgba8(layers, output));
    CHECK(output == oracle(front, back));
}

void replacementContinuity() {
    for (unsigned step = 0; step <= 256; ++step) {
        const Sample photo{red, blue, step, 5};
        const Sample label{{213, 105, 17, 143}, {75, 43, 210, 39}, 256 - step, 3};
        const Sample fading{clearGreen, {13, 135, 255, 202}, step, 8};
        checkOrder(photo, label);
        checkOrder(label, photo);
        checkOrder(fading, label);
        checkOrder(label, fading);
        for (auto sample : {photo, label, fading}) {
            sample.eighths = 8;
            Pixel upload{};
            CHECK(mir::mixRasterRgba8(sample.oldPixel, sample.newPixel, sample.step / 256.0, upload));
            CHECK(upload == oracle(sample, {}));
        }
    }
}

void rejectInvalidInputsBeforeWriting() {
    Pixel output = blue;
    const auto shortInput = std::span(red).first(3);
    CHECK(!mir::mixRasterRgba8(shortInput, red, 0, output));
    CHECK(!mir::mixRasterRgba8(red, shortInput, 1, output));
    CHECK(!mir::mixRasterRgba8(shortInput, shortInput, 0.5, std::span(output).first(3)));
    CHECK(!mir::compositeRasterRgba8({}, std::span(output).first(3)));
    for (double invalid : {-0.01, 1.01, std::numeric_limits<double>::infinity(),
                           std::numeric_limits<double>::quiet_NaN()}) {
        CHECK(!mir::mixRasterRgba8(red, blue, invalid, output));
        for (auto bad : {RasterLayer{red, blue, invalid}, RasterLayer{red, blue, 0, invalid},
                         RasterLayer{red, shortInput}, RasterLayer{shortInput, red}}) {
            const std::array layers{RasterLayer{red, red}, bad};
            CHECK(!mir::compositeRasterRgba8(layers, output));
        }
    }
    CHECK(output == blue);
}

} // namespace

int main() {
    uploadPixelsBeforeOpacity();
    layerOrderAndVisibility();
    replacementContinuity();
    rejectInvalidInputsBeforeWriting();
}
