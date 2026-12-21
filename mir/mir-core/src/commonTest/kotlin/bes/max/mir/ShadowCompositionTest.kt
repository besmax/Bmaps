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

class ShadowCompositionTest {
    @Test fun stageMovesBothEndsButNeverChangesDecorationOrMask() {
        val cache = TextureSlotCache()
        val pixels = TextureImage(1,1,byteArrayOf(0,0,0,-1))
        val quad = TexturedQuad(pixels, floatArrayOf(0f,0f,8f,0f,8f,8f,0f,8f),1f)
        val frame = GraphicsFrame(8,8,listOf(quad, quad),listOf(quad),1)
        assertTrue(cache.render(frame, { _, _ -> true }, { true }))
        val mask = AlphaMask(SceneImage(1,1,pixels.rgba), ScenePoint(4.0,4.0),8.0,8.0)
        val group = OverlayGroup(1,2,LayerComposition(.5,mask))
        val source = frame.decorateOverlay(group, LayerDecoration(6,-1,-8,3))
        assertContentEquals(intArrayOf(2,4,128,0,1,-1,6,-1,-8,3), source.stage(cache).packedGroups())
        assertContentEquals(intArrayOf(1,3,128,0,1), source.withoutDecoration().packedGroups())
    }
}
