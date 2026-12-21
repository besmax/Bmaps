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

class MaskCompositionTest {
    private val mask = AlphaMask(SceneImage(2, 1, byteArrayOf(1,2,3,0, 0,0,0,127)),
        ScenePoint(4.5, 4.5), 4.0, 2.0, 90.0)

    @Test fun rotatedMaskAndPickUseTheSamePixelCenter() {
        val scene = MirScene()
        val path = ScenePath("track", listOf(ScenePoint(0.0, -4.0), ScenePoint(0.0, 4.0)), -1, 3.0)
        scene.replaceComposedLayers(listOf(LayerGroup("g", listOf(PathLayer("p", listOf(path))))),
            mapOf("g" to LayerComposition(mask = mask, blend = LayerBlend.Screen)))
        val frame = scene.frame(SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 9, 9))
        assertEquals(127, mask.alphaAt(4, 5))
        assertNull(frame.pick(ScenePoint(4.5, 3.9)))
        assertEquals("track", frame.pick(ScenePoint(4.5, 5.2)))
        assertNull(frame.pick(ScenePoint(4.5, 7.0)))
    }

    @Test fun stagedOverlayKeepsItsMaskAfterOutgoingInsertion() {
        val image = TextureImage(1, 1, byteArrayOf(0,0,0,-1))
        val draw = TexturedQuad(image, floatArrayOf(0f,0f,9f,0f,9f,9f,0f,9f), 1f)
        val frame = GraphicsFrame(9, 9, listOf(draw, draw), listOf(draw), 1)
        val slots = TextureSlotCache()
        assertTrue(slots.render(frame, { _, _ -> true }, { true }))
        val result = frame.composeOverlays(listOf(OverlayGroup(1, 2, LayerComposition(.5, mask, LayerBlend.Multiply))))
            .stage(slots)
        assertEquals(4, result.frame.draws.size)
        assertContentEquals(intArrayOf(2,4,128,1,1), result.packedGroups())
        assertFailsWith<IllegalArgumentException> { frame.composeOverlays(listOf(OverlayGroup(0, 1))) }
    }
}
