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

class SurfaceMeshTest {
    private val a = ScenePoint(0.0, 0.0)
    private val b = ScenePoint(1.0, 0.0)
    private val c = ScenePoint(1.0, 1.0)
    private val quad = TexturedQuad(TextureImage(1,1,ByteArray(4) { -1 }),
        floatArrayOf(0f,0f,1f,0f,1f,1f,0f,1f), 1f)
    private val surface = TerrainGrid(2,2,FloatArray(4)).drape(
        GraphicsFrame(100,100,listOf(quad)), PerspectiveView(100,100,35), a, c, 1.0)!!

    @Test fun verticalFacesPreserveDepthAndRejectAlpha() {
        val words = surface.decorate { triangle(a, 0.0, b, 0.0, a, 20.0, -1) }!!.packedGroups()
        assertEquals(5 + 9 * 7, words.size)
        assertEquals(20f, Float.fromBits(words[words.size-4]))
        assertFailsWith<IllegalArgumentException> { surface.decorate { triangle(a,0.0,b,0.0,c,0.0,0) } }
        assertNull(surface.decorate { repeat(16383) { triangle(a,0.0,b,0.0,c,0.0,-1) } })
    }
}
