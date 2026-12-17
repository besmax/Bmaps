/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class MirLabAtlasTest {
    @Test fun atlasChecksAllAddressesAndRejectsTruncation() = runTest {
        assertFailsWith<IllegalArgumentException> { MirLabAtlas(byteArrayOf(1,2,3)) }
        val tiles = ByteArray(341 * 8) { byteArrayOf(0,0,0,4,-1,-40,-1,-39)[it % 8] }
        assertFailsWith<IllegalArgumentException> { MirLabAtlas(tiles.copyOf(tiles.size - 1)) }
        val atlas = MirLabAtlas(tiles)
        val a = atlas.open()
        val b = atlas.open()
        for (z in 0..4) for (x in 0 until (1 shl z)) for (y in 0 until (1 shl z)) {
            assertIs<TileReadResult.Available>(a.read(TileKey(z, x.toLong(), y.toLong())))
        }
        assertEquals(TileReadResult.Missing, a.read(TileKey(4,16,0)))
        assertEquals(TileReadResult.Missing, a.read(TileKey(5,0,0)))
        a.close()
        assertIs<TileReadResult.Failed>(a.read(TileKey(0,0,0)))
        assertIs<TileReadResult.Available>(b.read(TileKey(4,15,15)))
    }
}
