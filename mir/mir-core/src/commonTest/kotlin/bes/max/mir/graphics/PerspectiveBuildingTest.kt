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

class PerspectiveBuildingTest {
    private val tile = TexturedQuad(TextureImage(1,1,byteArrayOf(-1,-1,-1,-1)),
        floatArrayOf(0f,0f,400f,0f,400f,400f,0f,400f),1f)
    private val surface = TerrainGrid(2,2,FloatArray(4)).drape(GraphicsFrame(400,400,listOf(tile)),
        PerspectiveView(400,400,45), ScenePoint(0.0,0.0),ScenePoint(400.0,400.0),1.0)!!
    private val ring = listOf(ScenePoint(150.0,150.0),ScenePoint(250.0,150.0),
        ScenePoint(250.0,250.0),ScenePoint(150.0,250.0))

    @Test fun roofWallsAndOptionalShadow() {
        val city = assertNotNull(surface.decorate { extrude(ring,0.0,80.0,0xffeeeedd.toInt()) })
        val words = city.packedGroups()
        assertEquals(5 + (6+6+24)*7, words.size)
        assertTrue((5+6*7 until words.size step 7).map { words[it+6] }.toSet().size >= 3)
        assertEquals(80f, (5 until words.size step 7).maxOf { Float.fromBits(words[it+3]) })
        val shadow = assertNotNull(surface.decorate { extrude(ring.reversed(),0.0,80.0,-1, shadow = true) })
        assertTrue(shadow.packedGroups().size > words.size)
        assertFailsWith<IllegalArgumentException> { surface.decorate { extrude(ring,1.0,0.0,-1) } }
        assertNull(surface.decorate { repeat(1700) { extrude(ring,0.0,50.0,-1) } })
    }
}
