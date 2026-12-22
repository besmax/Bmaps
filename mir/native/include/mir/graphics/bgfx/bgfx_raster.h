/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#ifndef MIR_BGFX_RASTER_H
#define MIR_BGFX_RASTER_H

#include <mir/graphics/bgfx/bgfx_coordinator.h>

#ifdef __cplusplus
extern "C" {
#endif

/// One textured quad. xy and uv have corresponding corner order; opacity is an unsigned
/// 0..255 multiplier applied when compositing the premultiplied texture.
typedef struct mir_raster_quad {
    uint32_t slot;
    float xy[8]; /* TL, TR, BR, BL in top-left physical pixels */
    float uv[8]; /* corresponding normalized texture coordinates */
    uint8_t opacity;
} mir_raster_quad;

/** Half-open draw interval in preorder. Children must fit their parent.
 * Opacity scales the flattened premultiplied group once, from 0 to 255. */
typedef struct mir_bgfx_group {
    uint32_t first, end, opacity;
    /* Blend 0 source-over, 1 multiply, 2 screen. A pair of
     * contiguous full-pane themes starts at zero with blend 3 (replace)
     * followed by 4 (add). Their opacity bytes must sum to 255.
     * Mask 1 reserves the last
     * quad for axis-aligned coverage with integer edges and full UVs. */
#ifdef __cplusplus
    uint32_t blend = 0, mask = 0;
#else
    uint32_t blend, mask;
#endif
} mir_bgfx_group;

/** Submit up to eight isolated groups on the primary owner thread. A paired
 * submission uses pane-local coordinates and the same groups on each side.
 * Invalid ranges or exhausted resources reject the complete submission. */
int mir_bgfx_composed_frame(uint64_t owner, const mir_bgfx_plan* plan,
                            const mir_raster_quad* quads, size_t count, uint64_t atlas_slots,
                            const mir_bgfx_group* groups, size_t group_count, int paired);

/** Same owner and validation as mir_bgfx_composed_frame. Packed groups contain
 * first, end, opacity, blend, mask. An optional trailing five-word record
 * (-1, radius 0..64, straight ARGB, dx, dy) decorates a single overlay.
 * (-2, x, y, radius, zoom in thousandths) compares two theme groups.
 * Zero radius selects the right side of a vertical divider, otherwise the
 * secondary map is sampled inside a lens with 1..16 times magnification.
 * Version 2 of either perspective packet adds an opaque ARGB clear color
 * immediately after height. The background stays in screen space.
 * Plane and terrain version 3 append the first screen-space draw index after ARGB.
 * The suffix uses an identity transform and preserves the raster pass.
 * Terrain triangles reference only draws before the screen-space index.
 * Terrain starts with (-5, 1, pitch degrees, width, height), followed by
 * up to 49152 triangle vertices of seven words each. A triangle shares
 * one draw index. Each vertex holds that index, float bits for x, y, z
 * in pre-tilt pixels (positive z up), normalized u, v and premultiplied
 * ARGB. Translucent vertex colors select biased shadows without depth
 * writes. All three vertices must agree on shadow mode. Submit a complete
 * staged primary frame with matching generation.
 * A standalone (-4, 1, pitch degrees, width, height) selects a tilted raster
 * plane on the full primary viewport. Pitch ranges from 0 to 55 degrees.
 * (-3, azimuth, altitude, ambient, 0) shades one normal-map group.
 * Angles are millidegrees, ambient is in thousandths. Linear RGB encodes
 * east, south and up from -1 to 1 with missing samples transparent.
 * Offsets are signed physical pixels in [-512,512]. On refusal submit the
 * original masked group without the optional effect. */
int mir_bgfx_styled_frame(uint64_t owner, const mir_bgfx_plan* plan,
                          const mir_raster_quad* quads, size_t count, uint64_t atlas_slots,
                          const int32_t* words, size_t word_count, int paired);

/// A raster quad with marker-local clipping geometry and texel-center atlas bounds.
typedef struct mir_marker_quad {
    mir_raster_quad quad;
    float local[8]; /* TL, TR, BR, BL relative to the mask center */
    float half_width, half_height, radius, scale; /* positive half extents and pixels per local unit */
    float uv_min[2], uv_max[2]; /* normalized first and last atlas texel centers */
} mir_marker_quad;

/** Coordinator thread, sole primary window. Copies tightly packed premultiplied
 * RGBA8 in the target color space. Slots 0..63 survive swap-chain reset.
 * Release slots explicitly. Device recreation and stop clear all slots.
 * Up to 256 uploads and 8 MiB between frames, 128 MiB of raster textures
 * including overlap when changing a slot's dimensions. */
int mir_bgfx_raster_upload(uint64_t owner, uint64_t generation, uint32_t slot,
                           uint32_t width, uint32_t height,
                           const uint8_t* premultiplied_rgba, size_t bytes);

/** Optionally attach matching triangle geometry immediately after a successful
 * raster upload. Start with two opaque triangles covering the unit square,
 * followed by ordered paints, as produced by mir_vector_indexed.
 * The little-endian payload contains uint32 vertex and index counts, then
 * 12-byte vertices (float32 x,y in [0,1] from top left and premultiplied RGBA8)
 * and uint16 triangle indices. At most 65535 vertices and 65535 triangles.
 * Expanded buffers have separate 8 MiB per-frame and 32 MiB resident limits,
 * including deferred destruction. Failure preserves any previous attachment for the same raster. The next
 * successful raster upload or release of this slot drops its geometry. */
int mir_bgfx_indexed_upload(uint64_t owner, uint64_t generation, uint32_t slot,
                            const uint8_t* data, size_t bytes);

/** On the coordinator thread, write four values (count >= 4). Returns indexed
 * draws and raster batches in the last submitted frame, current live indexed
 * buffer bytes and indexed bytes uploaded for that frame. Byte counts use
 * expanded GPU vertices and indices. Rejected frames do not advance counters. */
int mir_bgfx_indexed_stats(uint64_t owner, uint64_t generation, uint64_t* values, size_t count);

/** Set comparison mode for the primary window generation before submitting
 * atlas frames. The setting survives resize. With enabled = 1, each eligible raster quad is followed by
 * its indexed overlay clipped to the right half of the window and the plan's
 * clip. With enabled = 0 (default), eligible draws use indexed geometry alone. */
int mir_bgfx_indexed_split(uint64_t owner, uint64_t generation, int enabled);

/** Idempotent. The slot becomes unavailable immediately. Its bytes remain
 * charged until the next successful frame drains the destruction queue. */
int mir_bgfx_raster_release(uint64_t owner, uint64_t generation, uint32_t slot);

/** Uses the plan's generation, revisions, camera and clip. Clears to #112233
 * and composites preblended layers in array order with premultiplied source-over.
 * Pass NULL and zero for a clear-only frame. Missing slots return MIR_BGFX_RESOURCES.
 * Rejected frames leave revisions and upload allowances unchanged. */
int mir_bgfx_raster_frame(uint64_t owner, const mir_bgfx_plan* plan,
                          const mir_raster_quad* quads, size_t count);

/** As above. Bit i marks slot i as a 2x2 page of independent tiles. Sampling
 * clamps to texel centers within each quadrant. Both dimensions must be even.
 * Matching indexed geometry replaces only opaque, full-UV, affine quads on
 * non-page slots, in submission order. */
int mir_bgfx_raster_atlas_frame(uint64_t owner, const mir_bgfx_plan* plan,
                                const mir_raster_quad* quads, size_t count, uint64_t atlas_slots);

/** Submit identical local quads to two equal views with one presentation.
 * Requires a full-window clip. Divide the longer axis (height for squares)
 * with integer division. Top/left uses textures, bottom/right prefers indexed
 * geometry. Fallback, validation and atlas semantics match the atlas frame.
 * An odd spare pixel separates the views. The split setting is ignored. */
int mir_bgfx_raster_pair(uint64_t owner, const mir_bgfx_plan* plan,
                         const mir_raster_quad* quads, size_t count, uint64_t atlas_slots);

/** Uses raster slots and frame semantics. Consecutive quads sharing a slot draw
 * together. Marker vertices use at most 4 MiB per frame. Radius must be in
 * [0, min(half_width, half_height)]. */
int mir_bgfx_marker_frame(uint64_t owner, const mir_bgfx_plan* plan,
                          const mir_marker_quad* quads, size_t count);

#ifdef __cplusplus
}
#endif
#endif
