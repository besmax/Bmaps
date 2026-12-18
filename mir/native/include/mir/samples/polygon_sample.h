/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#ifndef MIR_POLYGON_SAMPLE_H
#define MIR_POLYGON_SAMPLE_H

#include <mir/graphics/bgfx/bgfx_coordinator.h>

#ifdef __cplusplus
extern "C" {
#endif

/** Dedicated single-window sample on the coordinator thread. Reserves raster
 * slots 4..7 until stop. Camera time drives a repeating eight-second pan. */
int mir_polygon_sample(uint64_t owner, const mir_bgfx_plan* plan);

#ifdef __cplusplus
}
#endif
#endif
