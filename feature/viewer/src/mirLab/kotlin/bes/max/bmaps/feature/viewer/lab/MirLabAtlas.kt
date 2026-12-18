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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.bytestring.ByteString
import org.jetbrains.compose.resources.ExperimentalResourceApi

internal class MirLabAtlas(private val data: ByteArray) {
    private val offsets = IntArray(342)

    init {
        var offset = 0
        for (index in 0 until offsets.lastIndex) {
            require(data.size - offset >= 4)
            var size = 0
            repeat(4) { size = (size shl 8) or (data[offset++].toInt() and 255) }
            require(size in 4..(data.size - offset))
            require(data[offset].toInt() == -1 && data[offset + 1].toInt() == -40)
            offsets[index] = offset
            offset += size
        }
        require(offset == data.size)
        offsets[offsets.lastIndex] = offset + 4
    }

    fun open(): TileSource = object : TileSource {
        private var closed = false
        override suspend fun close() { closed = true }
        override suspend fun read(key: TileKey): TileReadResult {
            if (closed) return TileReadResult.Failed(TileReadFailure.CLOSED)
            if (key.level !in 0..4 || !key.isValidXyz()) return TileReadResult.Missing
            val side = 1 shl key.level
            val index = (side * side - 1) / 3 + key.row.toInt() * side + key.column.toInt()
            val bytes = ByteString(data.copyOfRange(offsets[index], offsets[index + 1] - 4))
            return TileReadResult.Available(bytes, RasterTileFormat.JPEG)
        }
    }

    companion object {
        val pyramid = TilePyramid(ZoomRange(0, 4))
        @OptIn(ExperimentalResourceApi::class)
        suspend fun load() = withContext(Dispatchers.Default) { MirLabAtlas(Res.readBytes("files/lab/world.bin")) }
    }
}
