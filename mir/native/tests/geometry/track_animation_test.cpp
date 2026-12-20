/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_pick.hpp>
#include <mir/geometry/track_animation.hpp>

#include <cassert>

using namespace mir;

int main() {
    TrackBlocks blocks;
    for (int i = -50000; i <= 50000; ++i) assert(blocks.append({{i, 0}, {0, 0}}));
    const auto full = *MeasuredTrack::prepare(blocks.snapshot());
    const auto detail = TrackDetail::prepare(full, {.5, 0});
    constexpr mir_camera_snapshot view{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
    const auto cache = TrackAnimation::prepare(*detail, view, {32, 8}, 2, 128);
    assert(cache && cache->edgeCount() < 5);
    assert(!TrackAnimation::prepare(full, view, {32, 8}, 2, 1));
    std::array<std::uint8_t, 32 * 8 * 4> pixels{};
    const TrackTarget target{32, 8, pixels};
    const FrameKey key{1, 1};
    auto frame = TrackFrame::begin(key, target, pixels.size());
    assert(frame && frame->draw(5, *cache, {4, 4, 0, .5}, 0xffffffff));
    auto picks = frame->finish();
    assert(picks.pick(key, {2, 4}) == 5 && !picks.pick(key, {6, 4}));
    assert(picks.pick(key, {10, 4}) == 5 && !picks.pick(key, {18, 4}));
    pixels.fill(0);
    assert(rasterTrack(*cache, {4, 4, 4, 1}, 0xffffffff, target));
    auto alpha = [&](int x) { return pixels[(4 * 32 + x) * 4 + 3]; };
    assert(!alpha(2) && alpha(6) && alpha(22));
    const auto shifted = pixels;
    pixels.fill(0);
    assert(rasterTrack(*cache, {4, 4, -4, 1}, 0xffffffff, target));
    assert(pixels == shifted);
    pixels.fill(0);
    assert(rasterTrack(*cache, {0, 0, 0, .5}, 0xffffffff, target));
    assert(alpha(14) && !alpha(18));
    pixels.fill(0);
    assert(!rasterTrack(*cache, {4, 0, 0, 1}, 0xffffffff, target));
    assert(!rasterTrack(*cache, {4, 4, 0, 2}, 0xffffffff, target));
    assert(!rasterTrack(*cache, {1e-20, 1e-20, 0, 1}, 0xffffffff, target));
    for (unsigned i = 0; i < 120; ++i) {
        pixels.fill(0);
        assert(rasterTrack(*cache, {4, 4, i * .125, 1}, 0xffffffff, target));
        if (i % 64 == 32) assert(pixels == shifted);
    }
}
