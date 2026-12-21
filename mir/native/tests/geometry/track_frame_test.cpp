/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_pick.hpp>
#include <mir/geometry/track_detail.hpp>

#include <cassert>
#include <type_traits>

using namespace mir;

int main() {
    TrackBlocks blocks;
    for (int i = -40; i <= 40; ++i) assert(blocks.append({{i, 0}, {0, 0}}));
    const auto full = *MeasuredTrack::prepare(blocks.snapshot());
    std::vector<double> samples(81);
    for (int i = 0; i <= 80; ++i) samples[i] = i;
    const auto detail = TrackDetail::prepare(full, {.5, 1e-6}, samples);
    assert(detail && detail->values().size() == 2);
    constexpr TrackStop stops[]{{0, 0xff0000ff}, {80, 0xffffff00}};
    const TrackGradient gradient{stops, detail->values(), TrackSampling::vertices, 0};
    constexpr mir_camera_snapshot camera{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 90};
    std::array<std::uint8_t, 64 * 64 * 4> expected{}, image{};
    assert(rasterTrack(full, camera, 5, {stops, samples, TrackSampling::vertices, 0}, {64, 64, expected}));
    constexpr FrameKey key{1, 1};
    auto frame = TrackFrame::begin(key, {64, 64, image, 4 * 8192}, image.size());
    assert(frame && frame->draw(5, detail->path(), camera, 5, gradient));
    assert(image == expected);
    auto active = std::move(*frame);
    assert(!frame->draw(6, full, camera, 5, 0xffffffff));
    auto picks = active.finish();
    assert(picks.pick(key, {32, 2}) == 5 && picks.pick(key, {32, 60}) == 5);
    assert(!active.finish().pick(key, {32, 2}));
    auto tiny = TrackFrame::begin({1, 2}, {64, 64, image, 2048}, image.size());
    assert(tiny && !tiny->draw(8, detail->path(), camera, 5, gradient));
    assert(image == expected && !tiny->finish().pick({1, 2}, {32, 2}));
    assert(!std::is_copy_constructible_v<TrackPicks>);
}
