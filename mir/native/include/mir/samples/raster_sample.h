/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/graphics/bgfx/bgfx_coordinator.h>

#ifdef __cplusplus
extern "C" {
#endif

/** Runs a single-window marker fixture on the coordinator thread. Mode 2 exercises clipping;
 * sample builds also expose dense, track and polygon modes. Returns a MIR_BGFX status. */
int mir_marker_sample(uint64_t owner, const mir_bgfx_plan* plan, int mode);
/// Submits the bundled raster fixture in a dedicated primary window. Reserves slots 0..13
/// until stop or device recreation. Use the active owner and matching plan generation.
int mir_raster_sample(uint64_t owner, const mir_bgfx_plan* plan);

#ifdef __cplusplus
}
#endif
