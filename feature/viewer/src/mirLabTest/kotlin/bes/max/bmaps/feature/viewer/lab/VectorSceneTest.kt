/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.tiles.VectorDetail
import bes.max.bmaps.core.mapengine.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class VectorSceneTest {
    private fun packet(): ByteArray {
        val data = mutableListOf<Byte>()
        fun word(n: Int) { for (shift in 24 downTo 0 step 8) data.add((n ushr shift).toByte()) }
        listOf(0x4d495232,8,41,90,2,1,3,2,0).forEach(::word)
        repeat(6) { word(0) }
        repeat(2) { word(1); data.add((it+1).toByte()) }
        return data.toByteArray()
    }

    @Test fun vectorParentResolvesThreeMoreLevelsAndPerPaneLifetime() = runTest {
        val map = readField(packet())
        assertEquals(ZoomRange(8,11),map.config.pyramid.levels)
        assertFalse(assertNotNull(map.terrain).hasRoute)
        val layer = map.layers.single()
        val first = layer.source.open()
        val second = layer.source.open()
        first.close()
        val key = TileKey(11,42*8L+3,90*8L+4)
        assertEquals(TileReadResult.Failed(TileReadFailure.CLOSED),first.read(key))
        val vector = assertIs<TileReadResult.Vector>(second.read(key))
        assertEquals(VectorDetail(8,3,4),vector.detail)
        assertEquals(2.toByte(),vector.bytes[0])
        assertEquals(TileReadResult.Missing,second.read(TileKey(8,40,90)))
        second.close()
    }

    @Test fun rejectsOversizedOrTruncatedGridBeforeAllocation() {
        assertFailsWith<IllegalArgumentException> { readField(packet().apply { this[24]=127 }) }
        assertFailsWith<IllegalArgumentException> { readField(packet().let { it.copyOf(it.size-1) }) }
    }
}
