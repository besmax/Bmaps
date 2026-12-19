/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import bes.max.mir.graphics.TextureImage

/** Canonical address in a source matrix. */
data class TileAddress(
    /** Declared sparse level ID. */
    val level: Int,
    /** Absolute column. */
    val column: Long,
    /** Absolute row. */
    val row: Long,
)

/** Axis-aligned source matrix with square source pixels. */
data class TileLevel(
    /** Increasing level identifier in 0 through 63. */
    val id: Int,
    /** Actual image width in pixels. */
    val widthPx: Long,
    /** Actual image height in pixels. */
    val heightPx: Long,
    /** Nominal tile width in pixels. */
    val tileWidth: Int,
    /** Nominal tile height in pixels. */
    val tileHeight: Int,
    /** World units per source pixel. */
    val unitsPerPixel: Double,
    /** Top left of the first tile. */
    val origin: ScenePoint = ScenePoint(0.0, 0.0),
    /** Absolute first column. */
    val firstColumn: Long = 0,
    /** Absolute first row. */
    val firstRow: Long = 0,
)

/** Caller-owned concurrent byte source. */
fun interface TileReader {
    /** Return immutable bytes within maxBytes or Missing. Switch off the owner for blocking IO. */
    suspend fun read(address: TileAddress, maxBytes: Long): MirResult<ByteArray>
}

/** One complete tile footprint including its actual edge size. */
data class TileTarget(
    /** Requested source address. */
    val address: TileAddress,
    /** Actual input width in pixels. */
    val sourceWidth: Int,
    /** Actual input height in pixels. */
    val sourceHeight: Int,
    /** Required output width in texels. */
    val outputWidth: Int,
    /** Required output height in texels. */
    val outputHeight: Int,
    /** Working storage allowance excluding input and result. */
    val maxScratchBytes: Long,
)

/** Concurrent worker for one source format. */
fun interface TilePainter {
    /** Produce one continuous immutable premultiplied RGBA8 texture at the requested size. */
    suspend fun paint(target: TileTarget, bytes: ByteArray): MirResult<TextureImage>
}

/** Conservative per-operation memory bounds in bytes. */
data class TileCost(
    /** Maximum encoded payload size. */
    val maxReadBytes: Long,
    /** Temporary storage per read. */
    val readScratchBytes: Long,
    /** Temporary storage per paint. */
    val paintScratchBytes: Long,
)

/** Source registration independent of viewport and display order. */
data class TileLayer(
    /** Stable layer identity. */
    val id: LayerId,
    /** Content identity without credentials. */
    val sourceId: String,
    /** Change when bytes or grid change. */
    val sourceRevision: Long,
    /** Matrices ordered coarse to fine. */
    val levels: List<TileLevel>,
    /** Union of half-open world rectangles. */
    val coverage: List<SceneBounds>,
    /** Borrowed until retirement. */
    val reader: TileReader,
    /** Worker bound to the content format. */
    val painter: TilePainter,
    /** Change when visual rules change. */
    val paintRevision: Long,
    /** Allocation bounds enforced by the callbacks. */
    val cost: TileCost,
)

/** Display settings for one registered layer. */
data class TilePlacement(
    /** Registered layer identity. */
    val id: LayerId,
    /** Layer opacity from zero through one. */
    val opacity: Float = 1f,
    /** Restrict requests to this declared level or use automatic selection. */
    val forcedLevel: Int? = null,
)
/** Positive per-view concurrency and memory ceilings. */
data class TileLimits(
    /** Concurrent reads. */
    val maxReads: Int,
    /** Concurrent painters. */
    val maxPainters: Int,
    /** Maximum waiting jobs. */
    val maxQueued: Int,
    /** Maximum candidate visits and clipping operations. */
    val maxPlanWork: Int,
    /** Base draw ceiling. */
    val maxDraws: Int,
    /** Base texture ceiling. */
    val maxImages: Int,
    /** Cold upload budget in bytes. */
    val maxUploadBytes: Long,
    /** Visible base texel budget in bytes. */
    val maxVisibleBytes: Long,
    /** Encoded cache and reservations in bytes. */
    val maxEncodedBytes: Long,
    /** Decoded cache and reservations in bytes. */
    val maxDecodedBytes: Long,
    /** Concurrent scratch storage in bytes. */
    val maxWorkingBytes: Long,
)
