/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint
import kotlin.test.*

class TerrainLightTest {
    private val grid = TerrainGrid(2, 2, floatArrayOf(0f, 10f, 0f, 10f))
    private val white = TextureImage(1, 1, ByteArray(4) { -1 })
    private fun tile(x: Float) = TexturedQuad(white,
        floatArrayOf(x,0f,x+50f,0f,x+50f,100f,x,100f), 1f)
    private val frame = GraphicsFrame(100, 100, listOf(tile(0f), tile(50f)))
    private val view = PerspectiveView(100, 100, 42)
    private val start = ScenePoint(0.0, 0.0)
    private val end = ScenePoint(100.0, 100.0)

    @Test fun sharedEdgeInterpolatesIntensityWithoutChangingDepthOrAlpha() {
        val light = TextureImage(2, 2, ByteArray(16) { if (it%8 < 3) 0 else -1 })
        val flat = grid.drape(frame, view, start, end, 1.0)!!.composition.packedGroups()
        val lit = grid.drape(frame, view, start, end, 1.0, light)!!.composition.packedGroups()
        for (i in 5 until lit.size step 7) {
            for (j in 0..5) assertEquals(flat[i+j], lit[i+j])
            assertEquals(-1, flat[i+6])
            val level = (Float.fromBits(lit[i+1]) * 255.0 / 100 + .5).toInt()
            assertEquals(0xff000000.toInt() or (level * 0x010101), lit[i+6])
        }
    }

    @Test fun rejectsMisalignedGrid() {
        assertFailsWith<IllegalArgumentException> { grid.drape(frame, view, start, end, 1.0, white) }
    }
}
