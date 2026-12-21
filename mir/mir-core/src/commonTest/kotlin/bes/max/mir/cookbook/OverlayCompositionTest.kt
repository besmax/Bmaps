/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.cookbook

import bes.max.mir.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import bes.max.mir.graphics.*

class OverlayCompositionTest {
    @Test fun maskedArrowKeepsItsIdAndIgnoresTheGlow() {
        val frame = arrowFrame()
        assertEquals("arrow", frame.pick(ScenePoint(32.0, 32.0)))
        assertNull(frame.pick(ScenePoint(32.0, 7.0)))
        assertEquals(LayerBlend.Screen, frame.groups.single().composition.blend)
    }

    @Test fun twoAlignedThemesShareTheSameCursor() {
        val cursor = quad(-1)
        val frame = fade(cursor)
        assertSame(cursor, frame.frame.draws.last())
        assertEquals(3, frame.frame.draws.size)
    }
}

private fun arrowFrame(): SceneFrame {
    val icon = VectorIcon(listOf(listOf(ScenePoint(.5,0.0), ScenePoint(1.0,1.0), ScenePoint(0.0,1.0))))
    val glow = icon.image(40, -1).decorate(LayerDecoration(6, 0x8000ffff.toInt()))
    val arrow = SceneMarker("arrow", ScenePoint(0.0,0.0), glow.image, 52.0)
    val mask = AlphaMask(SceneImage(1,1,byteArrayOf(0,0,0,-1)), ScenePoint(32.0,32.0), 52.0, 52.0)
    val style = LayerComposition(.8, mask, LayerBlend.Screen)
    val scene = MirScene()
    val root = LayerGroup("navigation", listOf(MarkerLayer("cursor", listOf(arrow))))
    scene.replaceComposedLayers(listOf(root), mapOf(root.id to style))
    return scene.frame(SceneViewport(Camera(0.0,0.0,1.0,0.0),64,64))
}

private fun quad(gray: Int) = TexturedQuad(
    TextureImage(1,1,byteArrayOf(gray.toByte(), gray.toByte(), gray.toByte(), -1)),
    floatArrayOf(0f,0f,64f,0f,64f,64f,0f,64f), 1f,
)

private fun fade(cursor: TexturedQuad): ComposedFrame {
    val alignment = Any()
    fun theme(gray: Int) = ThemeOutput(GraphicsFrame(64,64,listOf(quad(gray)), rasterEnd = 1), alignment)
    return TextureSlotCache().stageTransition(theme(240), theme(32), .5, listOf(cursor))
}
