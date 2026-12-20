/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/tiles/capacity.hpp>
#include <algorithm>

namespace mir::tiles {

CapacityState advance(CapacityState state, CapacitySample sample) noexcept {
    const auto ceiling = std::min(sample.demand, sample.limit);
    if (!ceiling) {
        CapacityState idle{};
        idle.cooldown = sample.pressure ? 3u : state.cooldown;
        return idle;
    }

    if (!state.retained) state.retained = state.cooldown ? 1u : 2u;
    if (state.retained > sample.limit) {
        state.retained = sample.limit;
        state.positiveWindows = 0;
    }
    const bool first = !state.covered && sample.event == CapacityEvent::firstUseful;
    state.covered |= first;
    const bool window = sample.event == CapacityEvent::window;
    if (sample.pressure) {
        if (!state.pressured || window) state.retained = std::max(1u, state.retained / 2);
        state.cooldown = 3;
        state.positiveWindows = 0;
    } else if (state.cooldown) {
        if (window) --state.cooldown;
    } else if (first) {
        state.retained = std::max(state.retained, std::min(4u, ceiling));
    } else if (window && state.covered) {
        if (state.retained < ceiling && sample.saturated && sample.benefit) {
            if (++state.positiveWindows >= 2) {
                ++state.retained;
                state.positiveWindows = 0;
            }
        } else {
            state.positiveWindows = 0;
        }
    }
    state.pressured = sample.pressure;
    state.target = std::min(state.retained, ceiling);
    return state;
}

} // namespace mir::tiles
