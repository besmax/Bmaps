/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track.h>

#include <cassert>
#include <cmath>

int main() {
    const double xy[]{0,0, 1,0, 2,1, 3,0, 4,0};
    double errors[5]{};
    const double peak[]{0,0,10,0,0};
    assert(mir_track_index(xy, 10, nullptr, 0, 0, errors, 5) == MIR_OK);
    assert(errors[2] >= 1 && errors[2] <= 2 && errors[1] == .5);
    assert(mir_track_index(xy, 10, peak, 5, 1, errors, 5) == MIR_OK);
    assert(std::signbit(errors[2]) && std::signbit(errors[1]));
    const double gap[]{0,NAN,0,0,0};
    assert(mir_track_index(xy, 10, gap, 5, 1, errors, 5) == MIR_OK);
    assert(std::signbit(errors[2]) && !std::signbit(errors[3]));
    assert(mir_track_index(xy, 9, peak, 5, 0, errors, 5) == MIR_INVALID_ARGUMENT);
    assert(mir_track_index(xy, 10, peak, 4, 0, errors, 5) == MIR_INVALID_ARGUMENT);
    assert(mir_track_index(xy, 10, peak, 5, 0, errors, 4) == MIR_INVALID_ARGUMENT);
    assert(mir_track_index(xy, 10, peak, 5, -1, errors, 5) == MIR_INVALID_ARGUMENT);
    const double missing[]{NAN,NAN,NAN,NAN,NAN};
    assert(mir_track_index(xy, 10, missing, 5, 0, errors, 5) == MIR_OK);
    assert(!std::signbit(errors[2]));
    const double mixed[]{NAN,NAN,NAN,4,NAN};
    assert(mir_track_index(xy, 10, mixed, 5, 0, errors, 5) == MIR_OK);
    assert(std::signbit(errors[2]));
    const double large[]{1e16,0, 1e16,0, 1e16+2,0};
    assert(mir_track_index(large, 6, nullptr, 0, 0, errors, 3) == MIR_OK);
    assert(errors[1] >= 1);
}
