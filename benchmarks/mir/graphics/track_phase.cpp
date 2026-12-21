/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_animation.hpp>

#include <algorithm>
#include <array>
#include <chrono>
#include <cstdio>
#include <vector>

using namespace mir;
using Clock = std::chrono::steady_clock;

static double milliseconds(Clock::time_point start, Clock::time_point end) {
    return std::chrono::duration<double, std::milli>(end - start).count();
}

int main() {
    TrackBlocks blocks;
    for (int i = -50000; i <= 50000; ++i) {
        if (!blocks.append({{i, 0}, {0, 0}})) return 1;
    }
    const auto full = MeasuredTrack::prepare(blocks.snapshot());
    if (!full) return 1;
    constexpr mir_camera_snapshot view{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
    std::vector<std::uint8_t> pixels(1920 * 1080 * 4);
    const auto start = Clock::now();
    const auto detail = TrackDetail::prepare(*full, {.25, 0});
    const auto simplified = Clock::now();
    if (!detail) return 1;
    const auto cache = TrackAnimation::prepare(*detail, view, {1920, 1080}, 6, 4096);
    const auto ready = Clock::now();
    if (!cache) return 1;

    std::array<double, 120> times{};
    for (int i = 0; i < 130; ++i) {
        std::fill(pixels.begin(), pixels.end(), 0);
        const auto frame = Clock::now();
        if (!rasterTrack(*cache, {20, 12, i * .5, 1}, 0x80ff0000, {1920, 1080, pixels})) return 1;
        if (i >= 10) times[i - 10] = milliseconds(frame, Clock::now());
    }
    std::sort(times.begin(), times.end());
    std::printf("LOD %.3f ms / projection %.3f ms / %zu visible edges / P50 %.3f ms P95 %.3f ms\n",
        milliseconds(start, simplified), milliseconds(simplified, ready), cache->edgeCount(), times[59], times[113]);
}
