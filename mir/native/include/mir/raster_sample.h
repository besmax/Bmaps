/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/bgfx_coordinator.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Dedicated single-window sample. Owns raster slots 0 through 13 until stop or device recreation. */
int mir_marker_sample(uint64_t owner, const mir_bgfx_plan* plan, int mode);
int mir_raster_sample(uint64_t owner, const mir_bgfx_plan* plan);

#ifdef __cplusplus
}
#endif
