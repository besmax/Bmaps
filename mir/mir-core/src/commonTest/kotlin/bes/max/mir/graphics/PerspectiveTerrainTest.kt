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

class PerspectiveTerrainTest {
    private val image = TextureImage(1, 1, byteArrayOf(-1,-1,-1,-1))
    private fun tile(x: Float, y: Float, w: Float, h: Float) = TexturedQuad(image,
        floatArrayOf(x,y,x+w,y,x+w,y+h,x,y+h), 1f)

    @Test fun sharedEdgeAcrossResolutionsAndMissingSamples() {
        val frame = GraphicsFrame(600, 400, listOf(tile(0f,0f,300f,400f),
            tile(300f,0f,300f,170f), tile(300f,170f,300f,230f)))
        val grid = TerrainGrid(3, 3, floatArrayOf(0f,0f,0f,0f,80f,0f,0f,Float.NaN,0f))
        val view = PerspectiveView(600,400,44)
        val scene = assertNotNull(grid.drape(frame, view, ScenePoint(0.0,0.0), ScenePoint(600.0,400.0), 1.0))
        val words = scene.composition.packedGroups()
        val edge = (5 until words.size step 7).filter {
            Float.fromBits(words[it+1]) == 300f && Float.fromBits(words[it+2]) == 170f
        }
        assertEquals(setOf(0,1,2), edge.map { words[it] }.toSet())
        assertEquals(setOf(68f), edge.map { Float.fromBits(words[it+3]) }.toSet())
        assertTrue((5 until words.size step 7).all { Float.fromBits(words[it+3]).isFinite() })
        val peak = ScenePoint(300.0,200.0)
        val screen = assertNotNull(view.project(peak,80.0))
        val hit = assertNotNull(scene.pick(screen))
        assertEquals(peak.y, hit.y, 1e-4)
        assertEquals(peak.x, hit.x, 1e-4)
        assertFailsWith<IllegalArgumentException> { TerrainGrid(1000,1000,FloatArray(0)) }
    }
}
