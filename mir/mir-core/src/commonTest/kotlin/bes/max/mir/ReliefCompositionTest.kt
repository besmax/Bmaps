/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*
import bes.max.mir.graphics.*

class ReliefCompositionTest {
    @Test fun adjacentTilesUseTheSameSlopeAndLightDoesNotInvalidateNormals() {
        fun tile(offset: Int) = ReliefTile(2,2,FloatArray(16) { (it%4+offset).toFloat() },1.0,1.0)
        val left = tile(0)
        val right = tile(2)
        assertContentEquals(left.normals.rgba, right.normals.rgba)
        val west = ReliefLight(270.0,45.0,0.0)
        val east = ReliefLight(90.0,45.0,0.0)
        assertTrue((left.shade(west).rgba[0].toInt() and 255) >= 253)
        assertTrue((left.shade(east).rgba[0].toInt() and 255) <= 2)
        val base = GraphicsFrame(8,8,emptyList())
        val xy = floatArrayOf(0f,0f,8f,0f,8f,8f,0f,8f)
        val lit = base.withRelief(listOf(left.quad(xy)), west)
        assertSame(left.normals, lit.frame.draws.single().image)
        assertEquals(-3, lit.packedGroups()[5])
    }

    @Test fun noDataNeverCreatesAnArtificialCliff() {
        val samples = FloatArray(16) { 100f }
        samples[5] = Float.NaN
        val tile = ReliefTile(2,2,samples,2.0,2.0)
        assertEquals(0, tile.normals.rgba[3].toInt())
        assertEquals(0, tile.normals.rgba[7].toInt())
        assertEquals(255, tile.normals.rgba[15].toInt() and 255)
        assertFailsWith<IllegalArgumentException> { ReliefTile(2,2, FloatArray(4),1.0,1.0) }
    }
}
