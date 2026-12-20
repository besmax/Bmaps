/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/tiles/capacity.hpp>
#undef NDEBUG
#include <cassert>
#include <limits>
#include <initializer_list>

using namespace mir::tiles;

int main() {
    CapacitySample sample{};
    sample.limit = 8;
    sample.demand = 12;
    auto state = advance({}, sample);
    assert(state.target == 2);
    sample.event = CapacityEvent::firstUseful;
    state = advance(state, sample);
    assert(state.target == 4);
    assert(advance(state, sample).target == 4);
    sample.event = CapacityEvent::window;
    for (int i = 0; i < 10; ++i) state = advance(state, sample);
    assert(state.target == 4);
    sample.benefit = true;
    sample.saturated = true;
    state = advance(state, sample);
    assert(state.target == 4);
    auto limited = sample;
    limited.event = CapacityEvent::demand;
    limited.limit = 3;
    auto cut = advance(state, limited);
    assert(cut.target == 3);
    assert(advance(cut, sample).target == 3);
    auto between = sample;
    between.event = CapacityEvent::demand;
    between.demand = 1;
    state = advance(state, between);
    assert(state.target == 1);
    state = advance(state, sample);
    assert(state.target == 5);
    auto hot = state;
    for (int i = 0; i < 6; ++i) hot = advance(hot, sample);
    assert(hot.target == 8);
    auto pressure = sample;
    pressure.pressure = true;
    pressure.event = CapacityEvent::demand;
    hot = advance(hot, pressure);
    assert(hot.target == 4);
    hot = advance(hot, pressure);
    assert(hot.target == 4);
    pressure.event = CapacityEvent::window;
    hot = advance(hot, pressure);
    assert(hot.target == 2);
    pressure.event = CapacityEvent::demand;
    pressure.pressure = false;
    hot = advance(hot, pressure);
    pressure.pressure = true;
    assert(advance(hot, pressure).target == 1);
    auto dip = sample;
    dip.event = CapacityEvent::demand;
    dip.demand = 1;
    auto returning = advance(state, dip);
    assert(returning.target == 1);
    dip.demand = 8;
    assert(advance(returning, dip).target == 5);
    sample.pressure = true;
    state = advance(state, sample);
    assert(state.target == 2);
    sample.pressure = false;
    auto pause = sample;
    pause.demand = 0;
    auto cooling = advance(state, pause);
    assert(cooling.target == 0);
    pause.demand = 8;
    pause.event = CapacityEvent::firstUseful;
    cooling = advance(cooling, pause);
    assert(cooling.target <= 2 && cooling.cooldown == 3);
    pause.limit = 0;
    assert(advance(cooling, pause).cooldown == 3);
    pause.limit = 8;
    pause.pressure = true;
    pause.event = CapacityEvent::demand;
    auto early = advance({}, pause);
    assert(!early.covered && early.target == 1);
    pause.pressure = false;
    pause.event = CapacityEvent::firstUseful;
    early = advance(early, pause);
    assert(early.covered && early.target == 1);

    for (int i = 0; i < 3; ++i) state = advance(state, sample);
    assert(state.target == 2);
    auto stable = sample;
    stable.saturated = stable.benefit = false;
    for (int i = 0; i < 10; ++i) early = advance(early, stable);
    assert(early.target == 1);
    auto rebound = sample;
    rebound.demand = 1;
    rebound.event = CapacityEvent::demand;
    auto transient = advance(state, rebound);
    rebound.demand = 8;
    assert(advance(transient, rebound).target == 2);
    sample.limit = 1;
    assert(advance(state, sample).target == 1);
    sample.limit = 0;
    assert(advance(state, sample).target == 0);
    sample.limit = 8;
    sample.demand = 0;
    state = advance(state, sample);
    assert(state.target == 0);
    sample.demand = 8;
    assert(advance(state, sample).target == 2);

    sample.event = CapacityEvent::firstUseful;
    state = advance(state, sample);
    assert(state.covered && state.target == 4);
    sample.event = CapacityEvent::window;
    state = advance(state, sample);
    assert(state.positiveWindows == 1);
    // Repeated low demand must not accumulate credit toward the next increase.
    sample.demand = 1;
    for (int i = 0; i < 12; ++i) state = advance(state, sample);
    assert(state.target == 1);
    sample.demand = 8;
    assert(advance(state, sample).target == 4);

    // Observed pan work counts (no window traces) on Honor and CPH2645, plus unsigned boundaries.
    for (const auto count : {3u, 6u, std::numeric_limits<unsigned>::max()}) {
        sample.demand = count;
        for (unsigned limit = 0; limit <= 12; ++limit) {
            sample.limit = limit;
            state = {};
            sample.event = CapacityEvent::firstUseful;
            state = advance(state, sample);
            sample.event = CapacityEvent::window;
            for (int i = 0; i < 64; ++i) {
                state = advance(state, sample);
                assert(state.target <= limit && state.target <= count);
                assert((state.target > 0) == (limit > 0));
            }
            assert(state.target == (limit < count ? limit : count));
        }
    }
}
