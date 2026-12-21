/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*

class PathDetailTest {
    private val lo = ScenePoint(-1.0, -1.0)
    private val hi = ScenePoint(10.0, 10.0)

    @Test fun zoomRestoresDetailAndCullingIncludesExcursions() {
        val xy = doubleArrayOf(0.0,0.0, 1.0,0.0, 2.0,1.0, 3.0,0.0, 4.0,0.0)
        val geometry = PathGeometry.packed(xy)
        xy.fill(0.0)
        val detail = PathDetail(geometry)
        assertContentEquals(intArrayOf(0,4), detail.edges(lo, hi, 2.0, 1))
        assertContentEquals(intArrayOf(0,1,1,2,2,3,3,4), detail.edges(lo, hi, .1, 4))
        assertNull(detail.edges(lo, hi, .1, 3))
        assertContentEquals(intArrayOf(1,2,2,3), detail.edges(ScenePoint(1.9,.9), hi, .1, 4))
        assertContentEquals(intArrayOf(), detail.edges(ScenePoint(7.0,7.0), hi, 0.0, 1))
    }

    @Test fun samplePeaksAndMissingIntervalsSurviveEvenOnStraightEdges() {
        val g = PathGeometry(List(5) { ScenePoint(it.toDouble(), 0.0) })
        for (peak in listOf(42.0, Double.NaN)) {
            val values = PathValues.vertices("v", doubleArrayOf(0.0,0.0,peak,0.0,0.0))
            assertContentEquals(intArrayOf(0,1,1,2,2,3,3,4), PathDetail(g, values, .1).edges(lo, hi, 10.0, 4))
        }
        assertContentEquals(intArrayOf(0,4), PathDetail(g).edges(lo, hi, .1, 1))
        assertNull(PathDetail(g).edges(lo, hi, 0.0, 1))
        assertFailsWith<IllegalArgumentException> { PathGeometry.packed(doubleArrayOf(1.0,2.0,3.0)) }
        assertFailsWith<IllegalArgumentException> { PathDetail(g, PathValues.segments("v", DoubleArray(4))) }
    }
}

class PathDetailBoundsTest {
    @Test fun matchingLengthDoesNotTurnASegmentChannelIntoVertices() {
        val geometry = PathGeometry.packed(doubleArrayOf(.0,.0, .5,.0, 1.0,.0))
        assertFailsWith<IllegalArgumentException> { PathDetail(geometry, PathValues.segments("s", DoubleArray(3))) }
    }

    @Test fun conservativeBoundsKeepSmallExcursionsAndGrowTheOutput() {
        val point = ScenePoint(.0, -1e-17)
        val geometry = PathGeometry(listOf(ScenePoint(.0,1.0), point, ScenePoint(.0,1.0)))
        assertContentEquals(intArrayOf(0,1,1,2), PathDetail(geometry).edges(point, point, 0.0, 2))
        val many = PathGeometry(List(1001) { ScenePoint(it.toDouble(),.0) })
        val detail = PathDetail(many, PathValues.vertices("v", DoubleArray(1001) { Double.NaN }))
        val lo = ScenePoint(.0,.0)
        val hi = ScenePoint(1000.0,.0)
        assertEquals(2_000, detail.edges(lo,hi,0.0,1000)?.size)
        assertContentEquals(intArrayOf(0,1000), detail.edges(lo,hi,.1,1))
    }
}
