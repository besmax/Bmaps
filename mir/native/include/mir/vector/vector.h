/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once
#include <stddef.h>
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif

/** Malformed input or unsupported geometry. */
#define MIR_VECTOR_INVALID (-1)
/** An input, output or processing budget was exceeded. */
#define MIR_VECTOR_LIMIT (-2)

/** Decode up to 1 MiB of raw or gzip MVT. Supply 1..64 ordered NUL-terminated
 * source names (up to 16384 bytes total) and one width per name (-1 for fill,
 * otherwise 0..4096 tile pixels). Tile size is in (0, 16384].
 * Reserve 9 floats per triangle, capacity 1..131072 triangles. Each record
 * contains rule index, tile-local draw ID, coverage alpha, then three xy pairs.
 * Returns triangle count or a negative MIR_VECTOR error without writing output.
 * Buffers must be disjoint and remain valid only for the duration of this call. */
int mir_vector_mesh(const uint8_t* bytes, size_t size, const int8_t* layers, size_t length,
                    const double* widths, size_t count, double pixels, float* output, size_t capacity);
/** Same mesh contract with an optional point-name buffer. Pass NULL and zero
 * to omit names, or at least 16897 bytes. Byte zero reports up to 64 records of
 * 264 bytes each. A record stores x and y as little-endian unsigned fractions
 * of 2^32, a one-byte UTF-8 length, then up to 255 bytes. Ignore padding.
 * Only the first point of each feature inside [0, extent) on both axes owns a name.
 * A negative result leaves both output buffers untouched. */
int mir_vector_mesh_names(const uint8_t* bytes, size_t size, const int8_t* layers, size_t length,
                          const double* widths, size_t count, double pixels, float* output, size_t capacity,
                          uint8_t* names, size_t names_capacity);
#ifdef __cplusplus
}
#endif
