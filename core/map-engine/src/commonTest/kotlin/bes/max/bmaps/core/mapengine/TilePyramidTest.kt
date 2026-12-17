/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class TilePyramidTest {
    @Test
    fun fullWorldAtLevel63AcceptsLastIntegerAddress() {
        val pyramid = RasterMapConfig(TilePyramid(ZoomRange(0, 63))).pyramid
        assertNull(pyramid.engineSize())
        assertEquals(TileKey(63, Long.MAX_VALUE, Long.MAX_VALUE - 1),
            pyramid.sourceKey(63, Long.MAX_VALUE - 1, Long.MAX_VALUE))
        assertNull(pyramid.sourceKey(63, Long.MIN_VALUE, 0L))
        assertNull(pyramid.sourceKey(63, 0L, -1L))
        assertNull(pyramid.sourceKey(-1, 0L, 0L))
        assertNull(pyramid.sourceKey(64, 0L, 0L))
    }

    @Test
    fun southernHalfWorldChecksOffsetsBeforeAddingOrigin() {
        val pyramid = TilePyramid(ZoomRange(1, 63), originRow = 1, columns = 2)
        val half = 1L shl 62
        assertEquals(TileKey(63, Long.MAX_VALUE, Long.MAX_VALUE),
            pyramid.sourceKey(62, half - 1, Long.MAX_VALUE))
        assertNull(pyramid.sourceKey(62, half, 0L))
        assertNull(pyramid.sourceKey(62, Long.MAX_VALUE, 0L))
        assertNull(pyramid.sourceKey(61, 0L, half))
    }

    @Test
    fun intAddressingWorksWhenPixelExtentExceedsAdapterLimit() {
        val pyramid = TilePyramid(ZoomRange(0, 23))
        val last: Int = (1 shl 23) - 1
        assertNull(pyramid.engineSize())
        assertEquals(TileKey(23, last.toLong(), 0), pyramid.sourceKey(23, 0, last))
        assertNull(pyramid.sourceKey(23, 0, last + 1))
    }

    @Test
    fun regionalCoverageRejectsOverflowAtLevel63() {
        val levels = ZoomRange(63, 63)
        val pyramid = TilePyramid(levels, originColumn = Long.MAX_VALUE - 1, columns = 2)
        assertEquals(TileKey(63, Long.MAX_VALUE, 0), pyramid.sourceKey(0, 0L, 1L))
        assertNull(pyramid.sourceKey(0, 0L, 2L))
        assertFailsWith<IllegalArgumentException> { pyramid.copy(originColumn = Long.MAX_VALUE) }
        assertFailsWith<IllegalArgumentException> { pyramid.copy(originRow = Long.MAX_VALUE, rows = 2) }
    }
}
