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

class ThemeCompositionTest {
    private val cache = TextureSlotCache()
    private fun draw() = TexturedQuad(TextureImage(1,1,byteArrayOf(1,2,3,-1)),
        floatArrayOf(0f,0f,8f,0f,8f,8f,0f,8f), 1f)
    private val current = GraphicsFrame(8,8,listOf(draw()), rasterEnd = 1)
    private val next = current.copy(draws = listOf(draw()))
    private val overlay = draw()
    private val key = Any()

    @Test fun incompleteOrMismatchedCoverageKeepsCurrentTheme() {
        val old = ThemeOutput(current, key)
        for (replacement in listOf(ThemeOutput(next, Any()), ThemeOutput(next, key, false))) {
            val result = cache.stageTransition(old, replacement, .5, listOf(overlay))
            assertEquals(current.draws + overlay, result.frame.draws)
            assertTrue(result.packedGroups().isEmpty())
        }
    }

    @Test fun sharedOverlayAndComplementaryWeightsSurviveReversal() {
        val old = ThemeOutput(current, key)
        val new = ThemeOutput(next, key)
        val result = cache.stageTransition(old, new, .5, listOf(overlay))
        assertEquals(current.draws + next.draws + overlay, result.frame.draws)
        assertContentEquals(intArrayOf(0,1,127,3,0,1,2,128,4,0), result.packedGroups())
        assertEquals(191, cache.stageTransition(old, new, .25).packedGroups()[2])
        assertEquals(next.draws, cache.stageTransition(old,new,1.0).frame.draws)
    }

    @Test fun twoThemesShareAllSlotsAndNeverDropTheOverlay() {
        val full = next.copy(draws = List(63) { draw() }, rasterEnd = 63)
        val old = ThemeOutput(current, key)
        val result = cache.stageTransition(old, ThemeOutput(full,key), .5, listOf(overlay))
        assertEquals(current.draws + overlay, result.frame.draws)
    }
}
