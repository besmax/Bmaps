/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.terrain.TerrainFace
import bes.max.bmaps.core.mapengine.terrain.TerrainVertex
import bes.max.bmaps.core.mapengine.tiles.VectorDetailSource
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.PackageLayer
import bmaps.feature.viewer.generated.resources.Res
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.io.bytestring.ByteString
import org.jetbrains.compose.resources.ExperimentalResourceApi

private val fileName = Regex("[A-Za-z0-9_-]+[.]bin")

internal fun fieldCatalog(text: String): List<LabSource> = text.lineSequence().mapNotNull { line ->
    val asset = line.substringBefore('\t')
    val title = line.substringAfter('\t',"").trim()
    if (asset.matches(fileName) && title.isNotEmpty()) LabSource(null,title,field = true,asset = asset) else null
}.distinctBy { it.asset }.toList()

@OptIn(ExperimentalResourceApi::class)
internal suspend fun localFields(): List<LabSource> = withContext(Dispatchers.IO) {
    try {
        fieldCatalog(Res.readBytes("files/terrain/catalog.txt").decodeToString())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
}

@OptIn(ExperimentalResourceApi::class)
internal suspend fun loadField(asset: String): LabMap = withContext(Dispatchers.IO) {
    require(asset.matches(fileName))
    readField(Res.readBytes("files/terrain/$asset"))
}

internal fun readField(data: ByteArray): LabMap {
    var offset = 0
    fun word(): Int {
        require(data.size-offset >= 4)
        var value = 0
        repeat(4) { value = (value shl 8) or (data[offset++].toInt() and 255) }
        return value
    }
    fun number() = Float.fromBits(word()).toDouble()
    fun point() = MapPoint(number(), number())
    fun vertex() = TerrainVertex(point(), number())
    val format = word()
    if (format == 0x4d495232) {
        val level = word()
        val x = word().toLong()
        val y = word().toLong()
        val columns = word()
        val rows = word()
        val width = word()
        val height = word()
        val length = word()
        require(level in 0..27 && columns in 1..64 && rows in 1..64 && columns*rows <= 256)
        require(width in 2..65 && height in 2..65 && (length == 0 || length in 2..256))
        val pyramid = TilePyramid(ZoomRange(level,level+VectorDetailSource.EXTRA_LEVELS), x,y,columns,rows,512)
        val field = SurfaceExtent(pyramid, MapWindow(0.0,0.0,1.0,1.0))
            .field(width,height,FloatArray(width*height) { Float.fromBits(word()) }, List(length) { point() })
        val tiles = List(columns*rows) {
            val size = word()
            require(size in 1..2097152 && size <= data.size-offset)
            val start = offset
            offset += size
            ByteString(data.copyOfRange(start,offset))
        }
        require(offset == data.size)
        val layer = TileLayer("vector", TileSourceFactory {
            surfaceTileSource(FieldTiles(pyramid, tiles, true), level)
        })
        return LabMap(MapConfig(pyramid, MapViewport(scale = 2.4), maxScale = 32.0),
            listOf(layer), field, vector = true)
    }
    require(format == 0x4d495231)
    val x = word().toLong()
    val y = word().toLong()
    val metres = number()
    val count = word()
    val length = word()
    require(count in 0..7000 && length in 2..256)
    val heights = FloatArray(37*37) { Float.fromBits(word()) }
    val faces = List(count) { TerrainFace(vertex(), vertex(), vertex(), word()) }
    val terrain = FieldTerrain(metres, heights, faces, List(length) { point() })
    val tiles = List(9) {
        val size = word()
        require(size in 24..524288 && size <= data.size-offset)
        val start = offset
        require(word() == 0x89504e47.toInt() && word() == 0x0d0a1a0a)
        require(word() == 13 && word() == 0x49484452 && word() == 384 && word() == 384)
        offset = start + size
        ByteString(data.copyOfRange(start, offset))
    }
    require(offset == data.size)
    val pyramid = TilePyramid(ZoomRange(14,14), x, y, 3, 3, 384)
    val config = MapConfig(pyramid, MapViewport(scale = 2.4), maxScale = 8.0)
    val layer = TileLayer("innsbruck", TileSourceFactory { FieldTiles(pyramid, tiles, false) })
    return LabMap(config, listOf(layer), terrain)
}

private class FieldTiles(
    private val pyramid: TilePyramid,
    private val tiles: List<ByteString>,
    private val vector: Boolean,
) : TileSource {
    private val closed = MutableStateFlow(false)
    override suspend fun close() { closed.value = true }

    override suspend fun read(key: TileKey): TileReadResult {
        if (closed.value) return TileReadResult.Failed(TileReadFailure.CLOSED)
        if (key.level != pyramid.levels.min || !key.isValidXyz()) return TileReadResult.Missing
        val x = key.column-pyramid.originColumn
        val y = key.row-pyramid.originRow
        if (x !in 0L until pyramid.columns.toLong() || y !in 0L until pyramid.rows.toLong()) return TileReadResult.Missing
        val tile = tiles[(y*pyramid.columns+x).toInt()]
        return if (vector) TileReadResult.Vector(tile, dense = true) else TileReadResult.Available(tile, RasterTileFormat.PNG)
    }
}

internal fun List<PackageLayer>.supportsSurfaceDetail(): Boolean {
    val layer = singleOrNull { it.visible && it.opacity > 0 } ?: return false
    return layer.content.isBasicVector && layer.tileWidth == 512 && layer.tileHeight == 512 &&
        layer.coordinateSystem == CoordinateSystemId.WebMercator && layer.zoomRange.max <= 27
}

internal fun surfaceTileSource(source: TileSource, level: Int): TileSource =
    VectorDetailSource(object : TileSource by source {
        override suspend fun read(key: TileKey): TileReadResult = when (val tile = source.read(key)) {
            is TileReadResult.Vector -> if (tile.dense) tile else tile.copy(dense = true)
            else -> tile
        }
    },level)
