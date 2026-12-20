/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mbtiles

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class VectorTileReadTest {
    @Test
    fun enforcesReaderBudgetOnColdOpenAndPreservesGzipBytes() = runBlocking {
        val path = Files.createTempFile("offline-vector-", ".mbtiles").toRealPath()
        try {
            val pbf = byteArrayOf(26, 7, 120, 2, 10, 1, 97, 40, 16)
            val gzip = ByteArrayOutputStream().apply { GZIPOutputStream(this).use { it.write(pbf) } }.toByteArray()
            val dense = ByteArray(2 * 1024 * 1024)
            val north = TileAddress(2, 1, 0)
            val south = TileAddress(2, 1, 3)
            val writer = MbTiles.create(path.toString(), mapOf("format" to "pbf"))
            try {
                writer.write(listOf(TileWrite(north, gzip), TileWrite(south, pbf)), emptyList(), 1_000_000)
                writer.write(listOf(TileWrite(TileAddress(2, 0, 0), dense)), emptyList(), 3_000_000)
            } finally {
                writer.close()
            }
            val reader = MbTiles.open(path.toString())
            try {
                assertEquals(dense.size, reader.read(TileAddress(2, 0, 0))?.size)
                assertEquals("pbf", reader.metadata()["format"])
                assertContentEquals(gzip, reader.read(north, gzip.size))
                assertContentEquals(pbf, reader.read(south, pbf.size))
                assertNull(reader.read(TileAddress(2, 2, 0), 1))
                assertFailsWith<MbTilesSizeExceeded> { reader.read(north, gzip.size - 1) }
                assertFailsWith<IllegalArgumentException> { reader.read(north, MbTiles.MAX_TILE_BYTES + 1) }
                assertContentEquals(gzip, reader.read(north))
            } finally {
                reader.close()
            }
        } finally {
            Files.deleteIfExists(path)
        }
    }
}
