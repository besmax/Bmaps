/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#ifndef MIR_DENSE_SAMPLE_H
#define MIR_DENSE_SAMPLE_H

#include <mir/graphics/bgfx/bgfx_coordinator.h>

#ifdef __cplusplus
extern "C" {
#endif

/// Per-submission counters and the reference symbol position for capture comparison.
typedef struct mir_dense_stats {
    uint32_t visible, animated, placeholders, batches, uploads, resident_textures;
    uint64_t upload_bytes, resident_bytes, decoded_bytes, frame_ns;
    double anchor_x_px, anchor_y_px;
} mir_dense_stats;

/** Coordinator thread. Modes 3 (shared) and 4 (unique) reserve raster slots
 * 12..63 for this owner's lifetime. On success write per-call submissions,
 * texture residency including the placeholder, currently reserved decoded
 * bytes, and elapsed native time through submission in nanoseconds. The
 * anchor is the expected center of the isolated circular symbol in window
 * pixels, measured from the top left. Match it to a presented capture. */
int mir_dense_sample(uint64_t owner, const mir_bgfx_plan* plan, int mode, mir_dense_stats* out);

#ifdef __cplusplus
}
#endif
#endif
