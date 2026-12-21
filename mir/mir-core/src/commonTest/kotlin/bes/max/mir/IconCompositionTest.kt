/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*

class IconCompositionTest {
    @Test fun tintAndDensityInvalidateArtworkButRotationReusesAlpha() {
        val shape = mutableListOf(ScenePoint(0.0,0.0), ScenePoint(.5,0.0), ScenePoint(.5,1.0), ScenePoint(0.0,1.0))
        val icon = VectorIcon(listOf(shape))
        shape.clear()
        val red = icon.image(8, 0x80ff0000.toInt())
        assertSame(red, icon.image(8, 0x80ff0000.toInt()))
        assertEquals(128, red.copyRgba()[3].toInt() and 255)
        assertEquals(0, red.copyRgba()[31].toInt())
        assertEquals(16, icon.image(16, -1).width)
        assertEquals(0, icon.image(16, 0xff0000ff.toInt()).copyRgba()[0].toInt())
        val scene = MirScene()
        scene.replaceLayers(listOf(MarkerLayer("icons", listOf(
            SceneMarker("arrow", ScenePoint(0.0,0.0), red, 8.0, 90.0)))))
        val frame = scene.frame(SceneViewport(Camera(0.0,0.0,1.0,0.0), 8, 8))
        assertEquals("arrow", frame.pick(ScenePoint(4.0, 2.0)))
        assertNull(frame.pick(ScenePoint(4.0, 6.0)))
    }

    @Test fun holesAndAntialiasingUseEvenOddCoverage() {
        val triangle = listOf(ScenePoint(0.0,0.0), ScenePoint(1.0,0.0), ScenePoint(0.0,1.0))
        val icon = VectorIcon(listOf(triangle))
        assertTrue((icon.image(4, -1).copyRgba()[15].toInt() and 255) in 1..254)
        assertTrue(VectorIcon(listOf(triangle, triangle)).image(4, -1).copyRgba().all { it == 0.toByte() })
    }
}
