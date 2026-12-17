/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/tile_transition.hpp>

#include <array>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <iostream>

namespace {

using mir::TileTransition;
using mir::TileTransitionContent;
using mir::TileTransitionMode;
using namespace std::chrono_literals;

#define CHECK(expression) do { \
    if (!(expression)) { \
        std::cerr << __FILE__ << ':' << __LINE__ << ": " #expression "\n"; \
        std::abort(); \
    } \
} while (false)

using Image = std::array<std::uint8_t, 16>;

constexpr Image photoA{52,112,78,255, 162,136,105,255, 213,181,125,255, 30,62,104,255};
constexpr Image photoB{67,141,96,255, 193,155,111,255, 234,203,159,255, 38,86,138,255};
constexpr Image photoC{90,155,115,255, 220,174,128,255, 248,213,165,255, 50,100,147,255};

constexpr Image labelA{240,224,208,255, 224,192,160,128, 9,70,101,0, 234,242,250,64};
constexpr Image labelB{11,22,33,0, 244,232,220,255, 240,208,176,128, 55,66,77,0};
constexpr Image labelAUpload{240,224,208,255, 112,96,80,128, 0,0,0,0, 59,61,63,64};
constexpr Image labelBUpload{0,0,0,0, 244,232,220,255, 120,104,88,128, 0,0,0,0};

struct Replay {
    TileTransitionContent content;
    Image initial;
    Image detail;
    Image retarget;
    Image initialUpload;
    Image detailUpload;
    Image finalUpload;
    Image firstSample;
    Image interrupted;
    Image nextSample;
    TileTransition::Time finished;
};

// Expected bytes use rational premultiplied interpolation with one nearest-byte
// rounding per sample. The retarget starts from the exact rounded display bytes.
constexpr Replay photos{
    TileTransitionContent::photo, photoA, photoB, photoC, photoA, photoB, photoC,
    {54,115,80,255, 165,138,106,255, 215,183,128,255, 31,64,107,255},
    {55,118,82,255, 168,140,106,255, 217,185,132,255, 32,67,111,255},
    {62,125,89,255, 178,147,110,255, 223,191,139,255, 36,74,118,255},
    184ms,
};
constexpr Replay labels{
    TileTransitionContent::labels, labelA, labelB, labelA, labelAUpload, labelBUpload, labelAUpload,
    {180,168,156,191, 145,130,115,160, 30,26,22,32, 44,46,47,48},
    {120,112,104,128, 178,164,150,192, 60,52,44,64, 29,30,31,32},
    {180,168,156,192, 145,130,115,160, 30,26,22,32, 44,45,47,48},
    148ms,
};

void checkFrame(const TileTransition& transition, TileTransition::Time elapsed, const Image& expected) {
    Image output{};
    CHECK(transition.sample(elapsed, output));
    CHECK(output == expected);
}

void replay(const Replay& fixture, TileTransitionMode mode) {
    TileTransition transition(mode, fixture.content);
    const bool adaptive = mode == TileTransitionMode::adaptive;
    constexpr auto budget = Image{}.size();
    CHECK(transition.expect(1));
    CHECK(transition.replace(1, 0ms, fixture.initial, budget));
    checkFrame(transition, 0ms, fixture.initialUpload);
    CHECK(transition.overlapBytes() == 0);

    CHECK(transition.expect(2));
    CHECK(transition.replace(2, 100ms, fixture.detail, budget));
    CHECK(transition.active(100ms) == adaptive);
    CHECK(transition.overlapBytes() == (adaptive ? budget : 0));
    checkFrame(transition, 100ms, adaptive ? fixture.initialUpload : fixture.detailUpload);
    checkFrame(transition, 112ms, adaptive ? fixture.firstSample : fixture.detailUpload);
    checkFrame(transition, 124ms, adaptive ? fixture.interrupted : fixture.detailUpload);

    CHECK(transition.expect(3));
    CHECK(transition.expect(4));
    CHECK(!transition.replace(3, 124ms, fixture.initial, budget));
    CHECK(transition.replace(4, 124ms, fixture.retarget, budget));
    CHECK(!transition.replace(4, 125ms, fixture.detail, budget));
    CHECK(!transition.replace(2, 129ms, fixture.detail, budget));
    CHECK(transition.overlapBytes() == (adaptive ? budget : 0));
    checkFrame(transition, 124ms, adaptive ? fixture.interrupted : fixture.finalUpload);
    checkFrame(transition, 136ms, adaptive ? fixture.nextSample : fixture.finalUpload);
    checkFrame(transition, 124ms, adaptive ? fixture.interrupted : fixture.finalUpload);

    CHECK(transition.active(fixture.finished - 1ms) == adaptive);
    transition.releaseCompleted(fixture.finished - 1ms);
    CHECK(transition.overlapBytes() == (adaptive ? budget : 0));
    CHECK(!transition.active(fixture.finished));
    checkFrame(transition, fixture.finished, fixture.finalUpload);
    transition.releaseCompleted(fixture.finished);
    transition.releaseCompleted(fixture.finished);
    CHECK(transition.overlapBytes() == 0);
    checkFrame(transition, fixture.finished, fixture.finalUpload);
}

void repeatedInterruptionAndOpacity() {
    TileTransition transition(TileTransitionMode::adaptive, TileTransitionContent::labels);
    CHECK(transition.expect(1));
    CHECK(transition.replace(1, 0ms, labelA));
    CHECK(transition.expect(2));
    CHECK(transition.replace(2, 100ms, labelB));

    // No earlier frame sampling is needed to reconstruct the interruption.
    CHECK(transition.expect(3));
    CHECK(transition.replace(3, 124ms, labelA));
    CHECK(transition.expect(4));
    CHECK(transition.replace(4, 136ms, labelB));
    checkFrame(transition, 136ms, labels.nextSample);
    CHECK(transition.overlapBytes() == Image{}.size());

    Image upload{};
    CHECK(transition.sample(136ms, upload));
    Image composited{};
    constexpr std::array background{80, 120, 160};
    for (std::size_t offset = 0; offset < upload.size(); offset += 4) {
        for (std::size_t channel = 0; channel < background.size(); ++channel) {
            // Fixed-function source-over at half layer opacity onto opaque RGB.
            const int numerator = 255 * upload[offset + channel]
                                + background[channel] * (510 - upload[offset + 3]);
            composited[offset + channel] = static_cast<std::uint8_t>((numerator + 255) / 510);
        }
        composited[offset + 3] = 255;
    }
    const Image expected{140,159,178,255, 127,147,167,255, 90,125,161,255, 94,131,168,255};
    CHECK(composited == expected);
    checkFrame(transition, 160ms, labelBUpload);
}

void budgetAndInvalidInput() {
    TileTransition transition(TileTransitionMode::adaptive, TileTransitionContent::photo);
    Image output = photoC;
    CHECK(!transition.sample(0ms, output));
    CHECK(output == photoC);
    CHECK(!transition.replace(0, 0ms, photoA));
    CHECK(transition.expect(0));
    CHECK(!transition.expect(0));
    CHECK(!transition.replace(0, -1ms, photoA));
    CHECK(!transition.replace(0, 0ms, {}));
    CHECK(!transition.replace(0, 0ms, std::span(photoA).first(15)));
    CHECK(transition.replace(0, 0ms, photoA, 0));

    CHECK(transition.expect(1));
    CHECK(transition.replace(1, 100ms, photoB, Image{}.size() - 1));
    CHECK(!transition.active(100ms));
    CHECK(transition.overlapBytes() == 0);
    checkFrame(transition, 100ms, photoB);
    CHECK(transition.expect(2));
    CHECK(!transition.expect(1));
    CHECK(!transition.replace(2, 99ms, photoA));
    CHECK(!transition.replace(2, 101ms, std::span(photoA).first(4)));
    CHECK(!transition.sample(99ms, output));
    CHECK(!transition.sample(100ms, std::span(output).first(4)));
    CHECK(output == photoC);
    checkFrame(transition, 101ms, photoB);
    CHECK(transition.replace(2, 101ms, photoA, Image{}.size()));
    CHECK(transition.active(102ms));
    CHECK(transition.expect(3));
    CHECK(transition.replace(3, 102ms, photoC, 0));
    CHECK(transition.overlapBytes() == 0);
    checkFrame(transition, 102ms, photoC);

    CHECK(transition.expect(4));
    constexpr auto latest = TileTransition::Time::max();
    CHECK(transition.replace(4, latest - 1ms, photoA));
    CHECK(transition.active(latest));
    checkFrame(transition, latest, photoC);
}

} // namespace

int main() {
    for (const auto& fixture : {photos, labels}) {
        TileTransition preferred(fixture.content);
        CHECK(preferred.expect(1) && preferred.replace(1, 0ms, fixture.initial));
        CHECK(preferred.expect(2) && preferred.replace(2, 1ms, fixture.detail, Image{}.size()));
        const bool photo = fixture.content == TileTransitionContent::photo;
        CHECK(preferred.active(120ms) == photo);
        CHECK(!preferred.active(121ms));
        checkFrame(preferred, 1ms, photo ? fixture.initialUpload : fixture.detailUpload);
        CHECK(preferred.expect(3) && preferred.replace(3, 125ms, fixture.retarget, 0));
        CHECK(!preferred.active(125ms) && preferred.overlapBytes() == 0);
    }
    for (auto mode : {TileTransitionMode::instant, TileTransitionMode::adaptive}) {
        replay(photos, mode);
        replay(labels, mode);
    }
    repeatedInterruptionAndOpacity();
    budgetAndInvalidInput();
}
