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

using namespace mir;

int main() {
    TrackBlocks blocks;
    for (int i : {-4, 4, -4}) assert(blocks.append({{i, 0}, {0, 0}}));
    const auto path = *MeasuredTrack::prepare(blocks.snapshot());
    constexpr TrackStop stops[]{{0, 0xff00ff00}, {1, 0xff0000ff}};
    constexpr double values[]{0, NAN};
    constexpr mir_camera_snapshot view{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
    std::array<std::uint8_t, 9 * 9 * 4> pixels{};
    const TrackTarget target{9, 9, pixels};
    const FrameKey key{1, 1};
    auto frame = TrackFrame::begin(key, target, pixels.size());
    assert(frame && frame->draw(5, path, view, 3, {stops, values, TrackSampling::edges, 0}));
    assert(pixels[4 * 40 + 1] == 255 && frame->finish().pick(key, {4, 4}) == 5);
    assert(path.blockAt(NAN) == path.snapshot().blockCount());
    assert(!TrackDetail::prepare(path, {1, 1}, {}, static_cast<TrackSampling>(2)));
    assert(!rasterTrack(path, view, 3, {stops, {}, static_cast<TrackSampling>(2), 0}, target));
}
