/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*

class DecorationCompositionTest {
    private val source = SceneImage(1,1, byteArrayOf(0,0,-1,-1))

    @Test fun glowUsesTransparentPaddingAndDoesNotChangeHits() {
        val glow = source.decorate(LayerDecoration(1, 0xffff0000.toInt()))
        assertEquals(3, glow.image.width)
        assertEquals(3, glow.image.height)
        assertEquals(1, glow.left)
        val rgba = glow.image.copyRgba()
        assertEquals(28, rgba[3].toInt())
        assertEquals(255, rgba[19].toInt() and 255)
        assertEquals(255, rgba[18].toInt() and 255)
        assertFalse(glow.hit(0,0))
        assertTrue(glow.hit(1,1))
    }

    @Test fun maskPrecedesShadowAndBudgetOnlyDropsDecoration() {
        val effect = LayerDecoration(1, -1, 3, -2)
        val masked = source.decorate(effect, AlphaMask(source, ScenePoint(10.0,10.0),1.0,1.0))
        assertTrue(masked.image.copyRgba().all { it == 0.toByte() })
        val fallback = source.decorate(effect, pixelBudget = 1)
        assertSame(source, fallback.image)
        val shadow = source.decorate(effect)
        assertEquals(5, shadow.image.width)
        assertEquals(4, shadow.image.height)
        assertEquals(28, shadow.image.copyRgba()[(3+5)*4+3].toInt())
    }
}
