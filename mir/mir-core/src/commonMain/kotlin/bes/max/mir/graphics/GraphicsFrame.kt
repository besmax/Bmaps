/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

/**
 * One submission in physical pixels, with the origin at the top left and y increasing downwards.
 * Keep all lists, coordinates and image bytes unchanged while the frame is in use.
 * Pass the original to [TextureSlotCache.stage] before each submission to include optional draws.
 */
data class GraphicsFrame(
    /** Target width in pixels, from 1 through 65,535. */
    val width: Int,
    /** Target height in pixels, from 1 through 65,535. */
    val height: Int,
    /** Back-to-front draw order. A submission supports up to 10,000 quads and 64 distinct images. */
    val draws: List<TexturedQuad>,
    /** Optional previous quads with caller-selected opacity. Only resident images or previews are reused. */
    val outgoing: List<TexturedQuad> = emptyList(),
    /** Exclusive raster end, at most the size of [draws]. Outgoing quads go here, before overlays. */
    val rasterEnd: Int = 0,
    /** Optional quads behind the raster range. [TextureSlotCache.stageTiles] allows partial opaque coverage. */
    val backdrop: List<TexturedQuad> = emptyList(),
    /** First raster index in [draws], after any background. Must lie between zero and [rasterEnd]. */
    val rasterStart: Int = 0,
) {
    /** Unique per frame instance, including copies. Retain this token without retaining image data. */
    val identity: Any = Any()
}

/** Maps the whole [image] onto four corners of a [GraphicsFrame]. */
data class TexturedQuad(
    /** Texture shared by identity across placements and frames. */
    val image: TextureImage,
    /** Eight pixel coordinates as clockwise x,y pairs from the image's top left. Each must stay finite when doubled. */
    val xy: FloatArray,
    /** Opacity multiplier from zero (transparent) through one (unchanged). */
    val opacity: Float,
    /** Optional normalized texture corners in [xy] order. Null samples the full image. */
    val uv: FloatArray? = null,
)

/**
 * An immutable texture identified by this instance. Reuse it for unchanged pixels.
 * The array is borrowed without copying and must never be modified after construction.
 */
class TextureImage(
    /** Width in texels, from 1 through 65,535. */
    val width: Int,
    /** Height in texels, from 1 through 65,535. */
    val height: Int,
    /** Tightly packed premultiplied RGBA8 rows from top to bottom. */
    val rgba: ByteArray,
    /**
     * Lower-resolution fallback for the same footprint, without a preview of its own.
     * By default the full image is a 2-by-2 atlas for independent quadrant sampling.
     * Both atlas dimensions must be even.
     */
    val preview: TextureImage? = null,
    /** Set false for a continuous texture whose preview covers the same normalized UV range. */
    val quadrantAtlas: Boolean = preview != null,
    /** Optional immutable packed geometry from VectorPaths.indexed for this exact texture. */
    val indexed: ByteArray? = null,
) {
    /** True when every alpha byte is 255. Computed once at construction. */
    val opaque: Boolean = (3 until rgba.size step 4).all { rgba[it] == (-1).toByte() }
}
