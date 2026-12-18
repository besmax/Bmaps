/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/graphics/bgfx/bgfx_raster.h>

#ifdef __cplusplus
extern "C" {
#endif

/** Single primary window on the coordinator thread. Reserve raster slot 63 until stop.
 * The sample derives its pan and zoom from the camera timestamp and clip size. */
int mir_track_sample(uint64_t owner, const mir_bgfx_plan* plan);

#ifdef __cplusplus
}
#endif
