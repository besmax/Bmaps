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

class PoiBatchTest {
    private class Pin(override val x: Double, override val icon: String) : PoiSymbol {
        override val y = 30.0
        override val opacity = .6f
    }

    @Test fun nonOverlappingDrawsShareRunsWithoutChangingPickOrderOrIdentity() {
        val pages = StandardPoi.pages()
        val icons = listOf("food", "health", "water", "culture")
        val pins = List(100) { Pin(it * 30.0 + 20, icons[it % icons.size]) }
        val placed = pages.placePois(pins, 3000, 60, 16f, project = { ScenePoint(it.x,it.y) })
        val draws = placed.poiDrawsByPage()
        assertEquals(pins, placed.map { it.poi })
        assertEquals(4, 1 + draws.zipWithNext().count { (a,b) -> a.image !== b.image })
        assertEquals(placed.size, draws.size)
        placed.forEach { item -> assertEquals(1, draws.count { it === item.draw }) }
        assertSame(pins[1], placed.single { it.contains(50f,30f) }.poi)
    }
}
