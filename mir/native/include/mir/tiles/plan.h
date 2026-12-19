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
 * Enumerates visible disjoint tile fragments in local world coordinates.
 * Input doubles: width/height in source pixels (exact through 2^52), tile width/height,
 * units per pixel, origin x/y, camera x/y, half viewport extents in world units,
 * clockwise radians, then half-open coverage rectangles (left, top, right, bottom).
 * Output records: zero-based column, row and clipped world rectangle. Both buffers
 * are caller-owned, disjoint and borrowed only for this call. Counts are in doubles.
 * Returns record count, -1 for invalid input or -2 on exhaustion (discard partial output).
 * Work bounds candidate visits and overlap tests. Remaining visits are returned in work.
 */
int mir_tile_plan_v1(const double* input, int count, double* output, int capacity, int* work);

#ifdef __cplusplus
}
#endif
