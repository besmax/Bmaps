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
/** Decode raw or gzip MVT (2 MiB maximum each) to normalized line and polygon paths.
 * Supply 1..64 distinct NUL-terminated layer names (16384 bytes total) and a
 * required name buffer as for mir_vector_mesh_names. Output is grouped in requested
 * layer order. Each path stores layer index, kind (2 line or 3 polygon), point
 * count and normalized xy pairs. Preserve polygon winding and clip to [0,1].
 * Returns floats used (capacity 1..1048576 floats) or a negative MIR_VECTOR error.
 * Pass exactly 17409 label bytes to also request named line segments. At byte
 * 16897 each label has two native float32 deltas in tile units (zero for a point).
 * Line anchors are midpoints of the longest segment owned by the tile.
 * Ignore output on error. Use disjoint buffers valid for the duration of this call. */
int mir_vector_paths(const uint8_t* bytes, size_t size, const int8_t* layers, size_t length,
                     float* output, size_t capacity, uint8_t* names, size_t names_capacity);
/** Same inputs, outputs and float-count result as mir_vector_paths, plus a
 * disjoint sidecar of up to 8 MiB. Discard all outputs on error. Point xy
 * pairs share the 1048576-float budget and the [-8,9] coordinate limit.
 * The first uint32 is the total sidecar bytes used, including this word.
 * All words are little-endian uint32 unless specified. Each present layer
 * in requested order writes its request index, extent, key count, value
 * count and feature count, then the keys, values and features in source order.
 * Strings are byte counts followed by UTF-8. Each value has a byte tag then
 * a payload (1 string, 2 float32, 3 float64, 4 int64, 5 uint64, 6 byte bool).
 * A feature writes a kind byte (1 point, 2 line, 3 polygon) with bit 7 set
 * for a following uint64 ID, tag pair count, key/value index pairs, then
 * either point count and normalized float32 xy pairs or path count in the
 * parallel path stream. The zero-based feature ordinal restarts per layer. */
int mir_vector_features(const uint8_t* bytes, size_t size, const int8_t* layers, size_t length,
                        float* output, size_t capacity, uint8_t* names, size_t names_capacity,
                        uint8_t* sidecar, size_t sidecar_capacity);
/** Render an opaque 512-square RGBA8 tile. Paths are compact float records:
 * signed one-based layer (negative for fill), count, then normalized xy pairs.
 * Rules start with background RGB and two zeros, followed by up to 64 triples
 * of zero-based layer, RGB and stroke width in thousandths of a pixel (0 fills).
 * Lengths count elements. Use disjoint buffers. Scale is 1..8 with child x,y
 * in [0,scale). Returns 1 on success, 0 on invalid input or budget exhaustion.
 * Discard partial output on failure. */
int mir_vector_render(const float* paths, size_t length, const int32_t* rules, size_t words,
                      int scale, int x, int y, uint8_t* output, size_t capacity);
/** Paint the same opaque child as mir_vector_render and box-filter every step by step
 * block with half-up channel rounding. Step must be a power of two in 2..64.
 * Supply exactly (512/step)^2 * 4 bytes of disjoint caller-owned RGBA8 output.
 * Buffers are borrowed for this call. Returns 1 on success, 0 on failure. */
int mir_vector_overview(const float* paths, size_t length, const int32_t* rules, size_t words,
                        int scale, int x, int y, int step, uint8_t* output, size_t capacity);
/** Prepare indexed triangles on a worker using the compact paths, rules and
 * child coordinates of mir_vector_render. rule_count counts int32_t words.
 * The opaque background precedes the paints in rule order. Widths use the
 * same 512-pixel child grid. Use disjoint buffers and pass capacity in bytes.
 * Returns bytes used or zero without writing on invalid input, unsupported
 * geometry or exhausted capacity/work limits. Fall back for the whole tile.
 * Little-endian output starts with uint32 vertex and index counts followed by
 * 12-byte vertices (float32 x,y in [0,1] and premultiplied RGBA8), then
 * uint16 triangle indices. At most 65535 vertices and 65535 triangles. */
int mir_vector_indexed(const float* paths, size_t length, const int32_t* rules, size_t rule_count,
                       int scale, int x, int y, uint8_t* output, size_t capacity);
#ifdef __cplusplus
}
#endif
