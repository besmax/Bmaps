/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_pick.hpp>

#include <cassert>

using namespace mir;

int main() {
    TrackBlocks blocks;
    for (int x : {-8, 0, 0, 8}) assert(blocks.append({{x, 0}, {0, 0}}));
    const auto full = *MeasuredTrack::prepare(blocks.snapshot());
    constexpr mir_camera_snapshot view{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
    auto shifted = view;
    shifted.center.tile_x = 3;
    const auto cache = TrackAnimation::prepare(full, view, {16, 8}, 2, 4);
    assert(cache && cache->edgeCount() == 2);
    std::array<std::uint8_t, 16 * 8 * 4> pixels{};
    const auto blank = pixels;
    const TrackTarget target{16, 8, pixels};
    auto frame = TrackFrame::begin({1, 1}, target, pixels.size());
    assert(frame && !frame->draw(5, *cache, {1, 1, 0, 1, 1}, 0xffffffff));
    assert(pixels == blank);
    assert(frame->draw(3, full, shifted, 1, 0xffffffff));
    const auto first = pixels;
    assert(!frame->draw(5, *cache, {2, 2, 0, 1}, 0xffff0000));
    assert(first == pixels);
    frame = TrackFrame::begin({1, 2}, target, pixels.size());
    assert(frame && frame->draw(5, *cache, {2, 2, 0, 1}, 0xffff0000));
    assert(!frame->draw(3, full, shifted, 1, 0xffffffff));
}
