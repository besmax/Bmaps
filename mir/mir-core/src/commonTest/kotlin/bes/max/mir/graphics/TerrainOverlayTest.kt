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

class TerrainOverlayTest {
    private val grid = TerrainGrid(2, 2, floatArrayOf(0f, 10f, 0f, 10f))
    private val white = TextureImage(1, 1, ByteArray(4) { -1 })
    private fun tile(x: Float) = TexturedQuad(white,
        floatArrayOf(x,0f,x+50f,0f,x+50f,100f,x,100f), 1f)
    private val frame = GraphicsFrame(100, 100, listOf(tile(0f), tile(50f)))
    private val view = PerspectiveView(100, 100, 42)
    private val start = ScenePoint(0.0, 0.0)
    private val end = ScenePoint(100.0, 100.0)

    @Test fun labelSuffixKeepsDecoratedSurfaceIndices() {
        val surface = assertNotNull(grid.drape(frame, view, start, end, 1.0))
        val decorated = assertNotNull(surface.decorate {
            triangle(start,0.0,end,1.0,ScenePoint(10.0,20.0),2.0,-1)
        })
        val before = decorated.packedGroups()
        val withLabel = decorated.withScreenOverlays(listOf(tile(10f)), -1)
        val packet = withLabel.packedGroups()
        assertContentEquals(intArrayOf(-5,3,42,100,100,-1,3), packet.copyOf(7))
        assertContentEquals(before.copyOfRange(5,before.size), packet.copyOfRange(7,packet.size))
        assertEquals(4, withLabel.frame.draws.size)
        assertEquals(3, decorated.frame.draws.size)
    }
}
