/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_clip.hpp>

#include <cassert>

using namespace mir;

int main() {
    constexpr mir_camera_snapshot camera{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1e18, 0};
    for (int direction : {-1, 1}) {
        TrackBlocks blocks;
        assert(blocks.append({{-direction, 0}, {-direction, 0}}));
        assert(blocks.append({{direction, 0}, {direction, 0}}));
        const auto line = *MeasuredTrack::prepare(blocks.snapshot());
        unsigned count = 0;
        assert(clipTrack(line, camera, {10, 12}, 0, [&](auto edge) {
            ++count;
            assert(edge.from.pixel == LocalPoint(5 - direction * 5, 6 - direction * 5));
            assert(edge.to.pixel == LocalPoint(5 + direction * 5, 6 + direction * 5));
        }));
        assert(count == 1);
    }
}
