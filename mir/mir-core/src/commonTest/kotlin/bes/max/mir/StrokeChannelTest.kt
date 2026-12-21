/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*

class StrokeChannelTest {
    @Test fun equivalentPalettesShareAStyleKey() {
        fun style() = StrokeStyle(2.0, StrokePaint.Gradient("level",
            ColorRamp(0.0 to 0x80ff0000.toInt(), 1.0 to 0xff0000ff.toInt()), 0))
        val first = style()
        assertEquals(first, style())
        assertEquals(first.hashCode(), style().hashCode())
        val ramp = (first.paint as StrokePaint.Gradient).ramp
        assertEquals(0xc05500aa.toInt(), ramp.colorAt(.5))
        assertNotEquals(ramp, ColorRamp(0.0 to 0, 1.0 to 1))
        assertFailsWith<IllegalArgumentException> { ColorRamp(0.0 to 0) }
    }

    @Test fun multipleRunsHaveCompactEdgesAndIndependentMissingSamples() {
        val geometry = PathGeometry(List(7) { ScenePoint(it.toDouble(), 0.0) }, intArrayOf(2, 4))
        assertEquals(listOf(0, 2, 4, 5), List(geometry.segmentCount, geometry::startVertex))
        val values = PathValues.segments("level", doubleArrayOf(1.0, Double.NaN, 0.0, 1.0))
        val paint = StrokePaint.Gradient("level", ColorRamp(0.0 to 0, 1.0 to -1), 123)
        val style = StrokeStyle(1.0, paint)
        val path = StyledPath("p", geometry, style, listOf(values))
        assertEquals(123, path.colorAt(1, .5))
        assertEquals(0, path.colorAt(2, 1.0))
        assertEquals(-1, path.colorAt(3, 0.0))
        assertFailsWith<IllegalArgumentException> { path.withStyle(style.copy(paint = paint.copy(channel = "other"))) }
    }

    @Test fun clientsCanInspectRunsStopsAndChannelAvailability() {
        val geometry = PathGeometry(List(8) { ScenePoint(0.0, it.toDouble()) }, intArrayOf(3, 5))
        assertEquals(listOf(0, 3, 5), List(geometry.runCount, geometry::runStart))
        assertEquals(listOf(0, 1, 3, 5, 6), List(geometry.segmentCount, geometry::startVertex))
        val ramp = ColorRamp(-0.0 to 4, 1.0 to 5)
        assertEquals(ColorRamp(0.0 to 4, 1.0 to 5), ramp)
        assertEquals(2, ramp.stopCount)
        assertEquals(1.0 to 5, ramp[1])
        val path = StyledPath("p", geometry, StrokeStyle(1.0, StrokePaint.Solid(0)),
            listOf(PathValues.vertices("v", DoubleArray(8))))
        assertTrue(path.hasChannel("v"))
        assertFalse(path.hasChannel("u"))
        assertFailsWith<IllegalArgumentException> { ramp.colorAt(Double.NaN) }
        assertFailsWith<IllegalArgumentException> { StyledPath("", geometry, path.style) }
        assertFailsWith<IllegalArgumentException> { path.style.copy(widthPx = Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { path.style.copy(widthPx = 0.0) }
    }
}
