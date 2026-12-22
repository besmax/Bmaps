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

class PoiLayoutTest {
    private data class Pin(
        override val x: Double, override val y: Double, override val icon: String = "food",
        override val opacity: Float = 1f, override val priority: Int = 0,
    ) : PoiSymbol

    private val pages = StandardPoi.pages()
    private fun place(input: List<Pin>, labels: List<TexturedQuad> = emptyList()) =
        pages.placePois(input, 500, 300, 20f, labels, project = { ScenePoint(it.x, it.y) })

    @Test fun labelWinsAndPickingRetainsOnlyPaintedPixelsAndCallerIdentity() {
        val pin = Pin(30.0, 40.0)
        val placed = place(listOf(pin, pin.copy(x = 50.0))).single()
        assertSame(pin, placed.poi)
        assertTrue(placed.contains(30f, 40f))
        assertFalse(placed.contains(20f, 30f))
        assertTrue(place(listOf(pin), listOf(placed.draw)).isEmpty())
        assertEquals(1, place(listOf(pin), listOf(placed.draw.copy(opacity = 0f))).size)
    }

    @Test fun eligibilityAndBoundsPrecedeCollision() {
        val pin = Pin(30.0, 40.0)
        val inputs = List(2100) { pin.copy(x = -3.0) } + pin.copy(opacity = Float.NaN) + pin
        assertSame(pin, place(inputs).single().poi)
        assertTrue(pages.placePois(inputs, 500, 300, 20f, project = { ScenePoint(it.x,it.y) },
            inside = { x, _ -> x > 21f }).isEmpty())
    }

    @Test fun prioritySurvivesOrderReversalAndOverflow() {
        val grid = PoiGrid.forSpan(100.0, 200.0)
        val points = List(3000) { Pin(it.toDouble(), 2.0) } + Pin(1.0, 2.0, priority = 1)
        assertSame(points.last(), grid.order(points).first())
        fun keep(input: List<Pin>) = PoiCandidates<Pin>().apply { input.forEach(::offer) }.entries
        assertEquals(2048, keep(points).size)
        assertTrue(points.last() in keep(points))
        assertEquals(keep(points).toSet(), keep(points.reversed()).toSet())
        assertNull(grid.prepare<Pin> { add -> repeat(16385) { add(points.first()) } })
    }

    @Test fun customPagesCanReplaceAllArtwork() {
        val blank = TextureImage(1, 1, ByteArray(4))
        val pages = PoiIconPages(emptyList(), blank) { null }
        val placed = pages.placePois(listOf(Pin(4.0,4.0)), 10, 10, 8f,
            project = { ScenePoint(it.x,it.y) }).single()
        assertFalse(placed.contains(4f,4f))
    }
}
