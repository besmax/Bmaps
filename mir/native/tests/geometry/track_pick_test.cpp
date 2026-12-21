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
    assert(blocks.append({{-12, 0}, {0, 0}}));
    assert(blocks.append({{12, 0}, {0, 0}}));
    const auto path = *MeasuredTrack::prepare(blocks.snapshot());
    constexpr mir_camera_snapshot view{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
    std::array<std::uint8_t, 9 * 9 * 4> pixels{};
    const TrackTarget target{9, 9, pixels};
    const FrameKey key{1, 3};
    auto frame = TrackFrame::begin(key, target, 324);
    assert(frame && !TrackFrame::begin(key, target, 323));
    assert(!frame->draw(0, path, view, 3, 0xffffffff));
    assert(frame->draw(41, path, view, 3, 0xffffffff));
    const double values[]{0, 24};
    constexpr TrackStop stops[]{{0, 0}, {12, 0}, {16, 0xff00ff00}};
    const TrackGradient paint{stops, values, TrackSampling::vertices, 0};
    assert(frame->draw(72, path, view, 1, paint));
    assert(frame->draw(91, path, view, .25, 0x01000000));
    auto picks = frame->finish();
    assert(!frame->draw(44, path, view, 1, 0xff0000ff));
    assert(picks.pick(key, {4.5, 4.5}) == 41);
    assert(picks.pick(key, {7.5, 4.5}) == 72);
    assert(picks.pick(key, {7.5, 3.5}) == 41);
    assert(!picks.pick(key, {7.5, 2.5}));
    assert(!picks.pick({2, 3}, {7.5, 4.5}) && !picks.pick({1, 4}, {7.5, 4.5}));
    assert(!picks.pick(key, {NAN, 4}) && !picks.pick(key, {-0.1, 4}) && !picks.pick(key, {9, 4}));
    pixels.fill(0);
    auto next = TrackFrame::begin({1, 4}, target, 324);
    assert(next && next->draw(99, path, view, 3, 0xffffffff));
    assert(next->finish().pick({1, 4}, {4, 4}) == 99);
    assert(picks.pick(key, {4, 4}) == 41);
}
