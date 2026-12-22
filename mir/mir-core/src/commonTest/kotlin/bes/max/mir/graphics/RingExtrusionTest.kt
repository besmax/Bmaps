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

class RingExtrusionTest {
    private fun box(a: Double, b: Double) = listOf(ScenePoint(a,a), ScenePoint(b,a), ScenePoint(b,b), ScenePoint(a,b))

    @Test fun courtyardIsOpenAndTheBudgetRejectsTheWholeShape() {
        val rings = listOf(box(0.0, 1.0), box(.25, .75))
        val faces = extrudeRings(rings, 0.0, 8.0, 256) { it.x }
        assertEquals(16, faces.count { !it.roof })
        val area = faces.filter { it.roof }.sumOf {
            val a = it.a.point
            val b = it.b.point
            val c = it.c.point
            kotlin.math.abs((b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x)) / 2
        }
        assertEquals(.75, area, 1e-8)
        assertTrue(faces.filter { it.roof }.all { it.a.height == 9.0 })
        assertTrue(extrudeRings(rings, 0.0, 8.0, faces.size - 1) { it.x }.isEmpty())
    }
}

class ThinRoofTest {
    @Test fun consecutiveFloatingPointRowsStillFormARoof() {
        val y = Double.fromBits(1.0.toBits() + 1)
        val end = Double.fromBits(y.toBits() + 1)
        val ring = listOf(ScenePoint(0.0, y), ScenePoint(1.0, y), ScenePoint(1.0, end), ScenePoint(0.0, end))
        assertEquals(2, extrudeRings(listOf(ring), 0.0, 1.0, 10) { 0.0 }.count { it.roof })
    }
}
