/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.*
import bmaps.feature.viewer.generated.resources.Res
import kotlinx.coroutines.*
import kotlinx.io.bytestring.ByteString
import org.jetbrains.compose.resources.ExperimentalResourceApi

@OptIn(ExperimentalResourceApi::class)
internal suspend fun loadField(): LabMap? = withContext(Dispatchers.Default) {
    val data = try {
        Res.readBytes("files/terrain/innsbruck.bin")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return@withContext null
    }
    try {
        readField(data)
    } catch (_: IllegalArgumentException) {
        null
    }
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
    require(word() == 0x4d495231)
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
    val config = RasterMapConfig(pyramid, MapViewport(scale = 2.4), maxScale = 8.0)
    val layer = RasterLayer("innsbruck", TileSourceFactory { FieldTiles(x, y, tiles) })
    return LabMap(config, listOf(layer), terrain)
}

private class FieldTiles(val x: Long, val y: Long, val tiles: List<ByteString>) : TileSource {
    private var closed = false
    override suspend fun close() { closed = true }
    override suspend fun read(key: TileKey): TileReadResult {
        if (closed) return TileReadResult.Failed(TileReadFailure.CLOSED)
        if (key.level != 14 || key.column !in x..x+2 || key.row !in y..y+2) return TileReadResult.Missing
        val index = ((key.row-y)*3 + key.column-x).toInt()
        return TileReadResult.Available(tiles[index], RasterTileFormat.PNG)
    }
}
