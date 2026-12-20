/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

namespace mir::tiles {

/** One event per owner update. A window is a complete, comparable active interval. */
enum class CapacityEvent { demand, firstUseful, window };

/**
 * Inputs for a single shared pool. The host rejects stale epochs and counts
 * running and runnable preparations once. Zero limit pauses new admission.
 * Set benefit only for a measured gain in useful work without worse pacing.
 * Missing feedback leaves benefit false. Pressure always preempts growth.
 */
struct CapacitySample {
    unsigned limit = 0;
    unsigned demand = 0;
    CapacityEvent event = CapacityEvent::demand;
    bool saturated = false;
    bool benefit = false;
    bool pressure = false;
};

/**
 * Value owned by one serialized caller, initially empty. Use target only
 * for new grants. Retain the other fields unchanged between events.
 * A transient dip in nonzero demand clamps only the returned target.
 * A smaller hard limit also clamps the retained capacity.
 */
struct CapacityState {
    unsigned target = 0;
    unsigned retained = 0;
    unsigned positiveWindows = 0;
    unsigned cooldown = 0;
    bool covered = false;
    bool pressured = false;
};

/**
 * Experimental admission rule. No clocks, threads or persistent storage.
 * Idle or zero capacity resets coverage but preserves
 * cooldown. One early ramp follows useful
 * coverage outside cooldown. Later increases require consecutive beneficial busy windows.
 */
CapacityState advance(CapacityState previous, CapacitySample sample) noexcept;

} // namespace mir::tiles
