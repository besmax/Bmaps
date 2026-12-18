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
 * clamps to texel centers within each quadrant. Both dimensions must be even. */
int mir_bgfx_raster_atlas_frame(uint64_t owner, const mir_bgfx_plan* plan,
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
