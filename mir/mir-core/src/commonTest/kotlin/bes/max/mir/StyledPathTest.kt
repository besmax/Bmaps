/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*

class StyledPathTest {
    private val points = List(5) { ScenePoint(it.toDouble(), 0.0) }
    private val geometry = PathGeometry(points, intArrayOf(3))
    private val ramp = ColorRamp(0.0 to 0xff000000.toInt(), 10.0 to -1)
    private fun style(name: String) = StrokeStyle(4.0, StrokePaint.Gradient(name, ramp, 123))

    @Test fun channelsFollowTheOriginalEdgesAcrossBreaks() {
        val heights = doubleArrayOf(0.0, 10.0, Double.NaN, 10.0, 0.0)
        val path = StyledPath("p", geometry, style("height"), listOf(
            PathValues.vertices("height", heights),
            PathValues.segments("slope", doubleArrayOf(0.0, 5.0, 10.0)),
        ))
        heights.fill(0.0)
        assertEquals(3, geometry.segmentCount)
        assertEquals(3, geometry.startVertex(2))
        assertEquals(0xff808080.toInt(), path.colorAt(0, .5))
        assertEquals(123, path.colorAt(1, .1))
        assertEquals(-1, path.colorAt(2, 0.0))
        val slope = path.withStyle(style("slope"))
        assertSame(geometry, slope.geometry)
        assertEquals(path.id, slope.id)
        assertEquals(0xff808080.toInt(), slope.colorAt(1, .8))
        assertEquals(-1, slope.colorAt(2, .5))
        assertEquals(123, path.colorAt(1, .5))
    }

    @Test fun geometryOwnsItsInputsAndKeepsCoincidentSamples() {
        val input = points.toMutableList()
        input[1] = input[0]
        val breaks = intArrayOf(2)
        val snapshot = PathGeometry(input, breaks)
        input.clear()
        breaks[0] = 4
        assertEquals(snapshot[0], snapshot[1])
        assertEquals(2, snapshot.startVertex(1))
        assertEquals(5, snapshot.vertexCount)
    }

    @Test fun interpolateTheScalarBeforeLookingUpTheColor() {
        val green = 0xff00ff00.toInt()
        val paint = StrokePaint.Gradient("x", ColorRamp(0.0 to 0, 1.0 to green, 4.0 to -1), 0)
        val path = StyledPath("p", PathGeometry(points.take(2)), StrokeStyle(1.0, paint),
            listOf(PathValues.vertices("x", doubleArrayOf(0.0, 4.0))))
        assertEquals(green, path.colorAt(0, .25))
        assertEquals(0x8000ff00.toInt(), paint.ramp.colorAt(.5))
        assertEquals(0, paint.ramp.colorAt(-1.0))
        assertEquals(-1, paint.ramp.colorAt(5.0))
        assertEquals(0xff808080.toInt(), ColorRamp(-Double.MAX_VALUE to 0xff000000.toInt(),
            Double.MAX_VALUE to -1).colorAt(0.0))
    }

    @Test fun rejectAmbiguousTopologyAndMalformedSamples() {
        for (starts in listOf(intArrayOf(0), intArrayOf(1), intArrayOf(4), intArrayOf(5),
            intArrayOf(3, 2), intArrayOf(2, 2), intArrayOf(2, 3))) {
            assertFailsWith<IllegalArgumentException> { PathGeometry(points, starts) }
        }
        assertFailsWith<IllegalArgumentException> { PathGeometry(points.take(1)) }
        assertFailsWith<IllegalArgumentException> { PathValues.vertices(" ", doubleArrayOf(0.0)) }
        assertFailsWith<IllegalArgumentException> { PathValues.vertices("a", doubleArrayOf(Double.POSITIVE_INFINITY)) }
        val channel = PathValues.segments("a", DoubleArray(3))
        assertFailsWith<IllegalArgumentException> { StyledPath("p", geometry, style("a"), listOf(channel, channel)) }
        assertFailsWith<IllegalArgumentException> { StyledPath("p", geometry, style("b"), listOf(channel)) }
        assertFailsWith<IllegalArgumentException> { StyledPath("p", geometry, style("a"),
            listOf(channel, PathValues.vertices("other", DoubleArray(4)))) }
        assertFailsWith<IllegalArgumentException> { ColorRamp(1.0 to 0, 1.0 to 1) }
        assertFailsWith<IllegalArgumentException> { ColorRamp(2.0 to 0, 1.0 to 1) }
        assertFailsWith<IllegalArgumentException> { ColorRamp(Double.NaN to 0, 1.0 to 1) }
        assertFailsWith<IllegalArgumentException> { StrokeStyle(Double.NaN, StrokePaint.Solid(0)) }
        val path = StyledPath("p", geometry, StrokeStyle(2.0, StrokePaint.Solid(0)))
        assertFailsWith<IllegalArgumentException> { path.colorAt(3, .5) }
        assertFailsWith<IllegalArgumentException> { path.colorAt(0, Double.NaN) }
    }
}
