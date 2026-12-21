/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track_detail.hpp>

#include <cassert>

using namespace mir;

int main() {
    TrackBlocks blocks;
    for (int i = 0; i < 3; ++i) assert(blocks.append({{i, 0}, {0, 0}}));
    const auto full = *MeasuredTrack::prepare(blocks.snapshot());
    for (int missing = 0; missing < 3; ++missing) {
        double values[]{1, 1, 1};
        values[missing] = NAN;
        auto detail = TrackDetail::prepare(full, {0, 100}, values);
        assert(detail && detail->values().size() == 3);
        assert(std::isnan(detail->values()[missing]));
    }
}
