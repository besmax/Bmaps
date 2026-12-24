/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*

/** Source content identity and coordinate mapping shared by all formats. */
data class TileGrid(
    /** Stable credential-free identifier. */
    val sourceId: String,
    /** Increment when data, coverage or levels change. */
    val revision: Long,
    /** Declared matrices, coarse to fine. */
    val levels: List<TileLevel>,
    /** Union of world rectangles. */
    val coverage: List<SceneBounds>,
)

/** Immutable registration template. Retain the same instance across camera changes. */
class MirTileSource private constructor(private val template: TileLayer) {
    internal fun bind(id: LayerId) = template.copy(id = id)

    /** Factories select the format before any bytes are requested. */
    companion object {
        /** A caller-defined codec and its allocation contract. */
        fun custom(grid: TileGrid, reader: TileReader, painter: TilePainter, paintRevision: Long, cost: TileCost) =
            MirTileSource(TileLayer(LayerId(grid.sourceId), grid.sourceId, grid.revision, grid.levels.toList(),
                grid.coverage.toList(), reader, painter, paintRevision, cost))

        /** Tightly packed premultiplied RGBA8 rows with actual edge dimensions. */
        fun raster(grid: TileGrid, reader: TileReader): MirTileSource {
            val size = grid.levels.maxOfOrNull { it.tileWidth.toLong() * it.tileHeight * 4 } ?: 0L
            return custom(grid, reader, rgbaTilePainter(), 0, TileCost(size, 0, 0))
        }

        /**
         * MVT geometry painted with the supplied schema and style at the source level ID.
         * Use complete 512-square tiles. Reserve 128 MiB of working capacity per worker.
         * Labels, feature queries and indexed rendering remain separate.
         */
        fun vector(
            grid: TileGrid, reader: TileReader, layers: List<String>, style: VectorFeatureStyle, paintRevision: Long,
        ): MirTileSource {
            val painter = VectorTilePainter(layers.toList(), style)
            return custom(grid, reader, painter, paintRevision, TileCost(2097152, 0, 128L shl 20))
        }
    }
}

internal data class VectorTilePainter(val names: List<String>, val style: VectorFeatureStyle) : TilePainter {
    override suspend fun paint(target: TileTarget, bytes: ByteArray): MirResult<bes.max.mir.graphics.TextureImage> {
        if (target.sourceWidth != 512 || target.sourceHeight != 512)
            return MirResult.Err(MirError.InvalidArgument)
        if (!mirNativeAvailable()) return MirResult.Err(MirError.DriverFailure)
        val rgba = decodeVectorFeatures(bytes, names)?.evaluate(style, target.address.level.toDouble())
            ?.renderRgba() ?: return MirResult.Err(MirError.SourceFailure)
        return rgbaTilePainter().paint(target, rgba)
    }
}

/** Back-to-front layer transaction for managed and declarative views. */
class MirTileLayers internal constructor() {
    /** Build an immutable-by-convention transaction for observation outside a renderer. */
    companion object {
        /** Evaluate the declaration now so snapshot reads belong to the caller. */
        fun snapshot(content: MirTileLayers.() -> Unit) = MirTileLayers().apply(content)
    }

    internal val sources = mutableListOf<TileLayer>()
    internal val placements = mutableListOf<TilePlacement>()

    /** Append a stable layer. A null forced level restores automatic density selection. */
    fun tileLayer(id: String, source: MirTileSource, opacity: Float = 1f, forcedLevel: Int? = null) {
        val key = LayerId(id)
        sources += source.bind(key)
        placements += TilePlacement(key, opacity, forcedLevel)
    }
}
