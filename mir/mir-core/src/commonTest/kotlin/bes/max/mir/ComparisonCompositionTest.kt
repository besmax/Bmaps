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

class ComparisonCompositionTest {
    @Test fun dividerCapturesOnlyTheHandleAndClampsDrag() {
        val divider = MapComparison.Divider(60.0)
        assertFalse(divider.hitHandle(ScenePoint(20.0,50.0), 5.0))
        assertTrue(divider.hitHandle(ScenePoint(64.0,50.0), 5.0))
        assertEquals(MapComparison.Divider(100.0), divider.drag(ScenePoint(200.0,20.0),100,80))
        assertFalse(divider.secondary(ScenePoint(59.5,20.0)))
        assertTrue(divider.secondary(ScenePoint(60.5,20.0)))
    }

    @Test fun lensPicksTheSampledPositionAndPreservesSharedOverlays() {
        val center = ScenePoint(30.0,30.0)
        val lens = MapComparison.Lens(center, 20.0, 2.0)
        assertEquals(ScenePoint(37.0,30.0), lens.source(ScenePoint(44.0,30.0)))
        assertEquals(ScenePoint(51.0,30.0), lens.source(ScenePoint(51.0,30.0)))
        assertFalse(lens.hitHandle(center,4.0))
        val draw = TexturedQuad(TextureImage(1,1,byteArrayOf(0,0,0,-1)),floatArrayOf(0f,0f,64f,0f,64f,64f,0f,64f),1f)
        val a = ThemeOutput(GraphicsFrame(64,64,listOf(draw)), Any())
        val result = TextureSlotCache().stageComparison(a,a,lens,listOf(draw))
        assertEquals(3,result.frame.draws.size)
        assertEquals(-2,result.packedGroups()[10])
        val missing = TextureSlotCache().stageComparison(a,ThemeOutput(a.frame, Any()),lens)
        assertTrue(missing.packedGroups().isEmpty())
    }
}
