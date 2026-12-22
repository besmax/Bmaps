/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.vector

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import bes.max.mir.graphics.TextureImage
import kotlin.test.*

class VectorLabelLayoutTest {
    @Test fun callerObstaclesAndPriorityWorkWithoutMapCoordinates() {
        val image = TextureImage(20, 10, ByteArray(800))
        val low = LabelCandidate("A", Offset(50f, 50f), 1f)
        val high = low.copy(text = "東京", priority = 5)
        val names = mutableListOf<String>()
        val layout = VectorLabelLayout<Offset>(100, 100, { it }, { it })
        fun draw(obstacles: List<Rect>) = layout.place(listOf(low, high), obstacles = obstacles,
            accepted = { name, _ -> names.add(name.text) }) { image }
        assertEquals(1, draw(emptyList()).size)
        assertEquals(listOf("東京"), names)
        assertTrue(draw(listOf(Rect(30f, 30f, 70f, 70f))).isEmpty())
    }

    @Test fun roadJoiningPreservesDirectionAndAvoidsForks() {
        val middle = Offset(50f, 50f)
        fun part(x: Float, y: Float) = LabelCandidate("Road", middle, 1f, path = listOf(middle, Offset(x, y)))
        val pair = listOf(part(10f, 50f), part(90f, 50f))
        assertEquals(3, connectedNames(pair) { it }.single().path.size)
        assertEquals(3, connectedNames(pair + part(50f, 10f)) { it }.size)
    }
}

class LabelHistoryTest {
    @Test fun changingSourcesResetsPriorityAndStationaryLoadsFreezeAnchors() {
        val history = LabelHistory<String, Int, Offset>()
        val name = LabelCandidate("A", Offset.Zero, 1f)
        history.present("west", 1, listOf(name))
        assertTrue(history.anchors("west", 1).isEmpty())
        assertEquals(listOf(name), history.anchors("west", 2))
        assertTrue(history.anchors("east", 2).isEmpty())
    }
}

class LabelDepthTest {
    @Test fun invalidPathNeverUsesShapingBudget() {
        val layout = VectorLabelLayout<Offset>(100, 100, { it }, { it })
        val label = LabelCandidate("Road", Offset.Zero, 1f, path = listOf(Offset.Zero, Offset.Unspecified))
        assertTrue(layout.place(listOf(label)) { fail("clipped road reached text shaping") }.isEmpty())
    }
}
