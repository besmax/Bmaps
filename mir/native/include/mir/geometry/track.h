/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#ifndef MIR_GEOMETRY_TRACK_H
#define MIR_GEOMETRY_TRACK_H

#include <mir/core/mir.h>

#ifdef __cplusplus
extern "C" {
#endif

/** CPU reference path draw. All lengths are element counts. Pointers are borrowed for the call.
 * xy contains camera-relative plane coordinate pairs in [-2^63, 2^63). runs lists vertex
 * offsets starting at zero, with at least two vertices per run. Empty values and stops select
 * solid ARGB8 color. Otherwise supply one value per vertex or per edge (excluding gaps) and
 * increasing pairs of stop value and signed ARGB8 integer encoded exactly in double.
 * NaN selects color for the entire incident edge. Scale is pixels per plane unit, angle is
 * clockwise in degrees and stroke is the physical pixel width. Destination is a separate
 * width × height premultiplied RGBA8 buffer, composited source-over. Discard output on error.
 * Returns MIR_OK, MIR_INVALID_ARGUMENT for invalid inputs or unrepresentable geometry,
 * MIR_OUT_OF_MEMORY for allocation failure or MIR_DRIVER_FAILURE for a failed draw. */
mir_status mir_track_render(const double* xy, size_t coordinates, const int32_t* runs, size_t run_count,
    const double* values, size_t value_count, const double* stops, size_t stop_elements,
    int32_t color, double scale, double angle, double stroke, int32_t width, int32_t height,
    uint8_t* rgba, size_t bytes);

#ifdef __cplusplus
}
#endif

#endif
