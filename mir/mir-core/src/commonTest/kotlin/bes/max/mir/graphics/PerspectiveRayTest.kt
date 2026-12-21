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

class PerspectiveRayTest {
    @Test fun lowerTriangleAndClippedGround() {
        val view = PerspectiveView(400,400,55)
        val tile = TexturedQuad(TextureImage(1,1,byteArrayOf(-1,-1,-1,-1)),
            floatArrayOf(0f,0f,400f,0f,400f,400f,0f,400f),1f)
        fun mesh(vararg heights: Float) = TerrainGrid(2,2,heights).drape(
            GraphicsFrame(400,400,listOf(tile)),view,ScenePoint(0.0,0.0),ScenePoint(400.0,400.0),1.0)!!
        val point = ScenePoint(100.0,300.0)
        val screen = view.project(point,45.0)!!
        val terrain = mesh(0f,0f,80f,20f)
        assertEquals(300.0, assertNotNull(terrain.pick(screen)).y, 1e-5)
        val high = view.project(ScenePoint(200.0,200.0),250.0)!!
        assertNull(view.ground(high))
        assertEquals(200.0, assertNotNull(mesh(250f,250f,250f,250f).pick(high)).y, 1e-5)
    }
}
