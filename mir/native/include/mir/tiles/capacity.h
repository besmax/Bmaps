/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#ifdef __cplusplus
extern "C" {
#endif

/**
 * Advance a single caller-owned capacity policy. State is a borrowed array
 * of five ints initialized to zero and retained unchanged between calls.
 * One serialized owner supplies nonnegative limit and demand. Event is
 * demand (0), first useful result (1) or complete feedback window (2).
 * Flags combine saturation (1), measured benefit (2) and pressure (4).
 * Returns a new admission target, zero to pause, or -1 on invalid input
 * without changing state. No allocation, callbacks or worker management.
 */
int mir_tile_capacity_v1(int* state, int count, int limit, int demand, int event, int flags);

#ifdef __cplusplus
}
#endif
