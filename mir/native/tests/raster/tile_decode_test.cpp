/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/tile_decode.hpp>

#include <algorithm>
#include <array>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <iterator>
#include <string>

namespace {
using namespace mir;
using Bytes = std::vector<std::uint8_t>;

#define CHECK(expr) do { if (!(expr)) { std::fprintf(stderr, "line %d: %s\n", __LINE__, #expr); std::exit(1); } } while (false)

Bytes fixture(const char* name) {
    std::ifstream input(std::string(MIR_TEST_PNG) + "/" + name, std::ios::binary);
    CHECK(input.good());
    return {std::istreambuf_iterator<char>(input), {}};
}

void checkPixels(const char* name, unsigned width, unsigned height) {
    TileDecodeQueue q({});
    constexpr auto id = UINT64_MAX;
    CHECK(q.beginRead(id) == TileStatus::ok);
    CHECK(q.completeRead(id, fixture(name)) == TileStatus::ok);
    auto result = q.decodeOne();
    CHECK(result && result->id == id && result->status == TileStatus::ok);
    auto image = q.takeUpload();
    CHECK(image && image->id == id && image->width == width && image->height == height);
    CHECK(image->rgba.size() == width * height * 4);
    for (unsigned y = 0; y < height; ++y) {
        for (unsigned x = 0; x < width; ++x) {
            std::array<unsigned, 4> expected{};
            if (width == 3) {
                for (unsigned c = 0; c < 3; ++c) expected[c] = (17*y + 39*(3*x+c)) % 256;
                expected[3] = 255;
            } else if (std::string(name) == "grid.png") {
                unsigned v = x % 20 == 0 || y % 20 == 0 ? 20 : 250;
                expected = {v, v, v, 255};
            } else if (x >= 48 && y >= 16 && y < 32) {
                expected = {64, 160, 255, 128};
            }
            CHECK(std::equal(expected.begin(), expected.end(), image->rgba.begin() + 4*(width*y+x)));
        }
    }
}

void rejected(Bytes bytes, TileStatus reason, TileDecodeLimits limits = {}) {
    TileDecodeQueue q(limits);
    CHECK(q.beginRead(0) == TileStatus::ok);
    CHECK(q.completeRead(0, bytes) == TileStatus::ok);
    auto result = q.decodeOne();
    CHECK(result && result->id == 0 && result->status == reason);
    CHECK(!q.takeUpload() && !q.decodeOne());
    CHECK(q.beginRead(0) == TileStatus::ok);
}

void malformed() {
    auto good = fixture("tint.png");
    for (auto index : {0u, 32u, 45u}) {
        auto bad = good;
        bad[index] ^= 1;
        rejected(bad, TileStatus::corrupt);
    }
    auto bad = good;
    bad[33] = 0xff;
    rejected(bad, TileStatus::corrupt);
    bad = good;
    bad.pop_back();
    rejected(bad, TileStatus::corrupt);
    good.push_back(0);
    rejected(good, TileStatus::corrupt);
    rejected(fixture("gray.png"), TileStatus::unsupported);
    rejected(fixture("bad-stream.png"), TileStatus::corrupt);
    rejected(fixture("long-stream.png"), TileStatus::corrupt);
    rejected(fixture("grid.png"), TileStatus::tooLarge, {.maxDimension = 63});
    rejected(fixture("grid.png"), TileStatus::tooLarge, {.maxDecodedBytes = 16383});
}

void backpressure() {
    auto png = fixture("grid.png");
    TileDecodeQueue q({.ioSlots = 2, .decodeSlots = 1, .stagingSlots = 1, .uploadSlots = 1,
                       .maxEncodedBytes = png.size()});
    CHECK(q.beginRead(1) == TileStatus::ok);
    CHECK(q.beginRead(1) == TileStatus::duplicate);
    CHECK(q.beginRead(2) == TileStatus::ok);
    CHECK(q.beginRead(3) == TileStatus::busy);
    CHECK(!q.takeUpload() && !q.decodeOne());
    CHECK(q.completeRead(2, png) == TileStatus::ok);
    CHECK(q.beginRead(3) == TileStatus::ok);
    CHECK(q.completeRead(3, png) == TileStatus::busy);
    auto result = q.decodeOne();
    CHECK(result && result->id == 2);
    CHECK(q.completeRead(3, png) == TileStatus::ok);
    CHECK(!q.decodeOne());
    auto first = q.takeUpload();
    CHECK(first && first->id == 2);
    result = q.decodeOne();
    CHECK(result && result->id == 3);
    CHECK(!q.takeUpload());
    CHECK(q.beginRead(2) == TileStatus::duplicate);
    CHECK(!q.finishUpload(3) && q.finishUpload(2));
    auto second = q.takeUpload();
    CHECK(second && second->id == 3);
    CHECK(q.finishUpload(3));
    CHECK(q.cancelRead(1));
    CHECK(q.completeRead(1, png) == TileStatus::unknown);
    CHECK(q.beginRead(1) == TileStatus::ok);
    png.push_back(0);
    CHECK(q.completeRead(1, png) == TileStatus::tooLarge);
    CHECK(q.beginRead(1) == TileStatus::ok);
}

void decodePeak() {
    const auto png = fixture("rgb.png");
    // Two 111-byte encoded buffers, five 10-byte filtered rows, 60 RGBA
    // bytes and the 64 KiB inflate workspace allowance.
    constexpr std::size_t peak = 111 + 111 + 50 + 60 + 65536;
    CHECK(png.size() == 111);
    rejected(png, TileStatus::tooLarge, {.maxDecodePeakBytes = peak - 1});
    TileDecodeQueue q({.maxDecodePeakBytes = peak});
    CHECK(q.beginRead(1) == TileStatus::ok);
    CHECK(q.completeRead(1, png) == TileStatus::ok);
    auto result = q.decodeOne();
    CHECK(result && result->status == TileStatus::ok);
    auto upload = q.takeUpload();
    CHECK(upload && upload->rgba.size() == 60);
}

void discardStale() {
    const auto png = fixture("grid.png");
    TileDecodeQueue q({.ioSlots = 1, .decodeSlots = 3, .stagingSlots = 2, .uploadSlots = 1});
    CHECK(!q.discard(99));
    CHECK(q.beginRead(0) == TileStatus::ok);
    CHECK(q.discard(0));
    CHECK(q.completeRead(0, png) == TileStatus::unknown);

    for (auto id : {1u, 2u, 3u}) {
        CHECK(q.beginRead(id) == TileStatus::ok);
        CHECK(q.completeRead(id, png) == TileStatus::ok);
    }
    CHECK(q.beginRead(4) == TileStatus::ok);
    CHECK(q.completeRead(4, png) == TileStatus::busy);
    CHECK(q.discard(2));
    CHECK(!q.discard(2));
    CHECK(q.completeRead(4, png) == TileStatus::ok);
    for (auto id : {1u, 3u}) {
        auto result = q.decodeOne();
        CHECK(result && result->id == id && result->status == TileStatus::ok);
    }
    CHECK(!q.decodeOne());
    CHECK(q.discard(3));
    CHECK(!q.discard(3));
    auto result = q.decodeOne();
    CHECK(result && result->id == 4 && result->status == TileStatus::ok);

    auto upload = q.takeUpload();
    CHECK(upload && upload->id == 1);
    CHECK(!q.discard(1));
    CHECK(q.beginRead(1) == TileStatus::duplicate);
    CHECK(!q.takeUpload());
    CHECK(q.finishUpload(1));
    CHECK(q.beginRead(1) == TileStatus::ok);
    upload = q.takeUpload();
    CHECK(upload && upload->id == 4);
}

}

int main() {
    checkPixels("grid.png", 64, 64);
    checkPixels("tint.png", 64, 64);
    checkPixels("rgb.png", 3, 5);
    malformed();
    backpressure();
    decodePeak();
    discardStale();
}
