/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.mapengine.*
import kotlinx.collections.immutable.toImmutableList
import kotlin.test.*

class ReviewTrackTest {
    private fun sample(time: Long, value: Double, run: Int = 1) = ChartPoint("$time", time, value, run)
    private fun position(t: Long, lon: Double) = ReviewPoint("$t", t, TrackCoordinate(.0, lon), "seg:1")

    @Test fun alignWithinOneRunAndRejectAmbiguousMeasurements() {
        val points = (0L..4L).map { position(it * 1000, it * .001) }
        val channel = listOf(sample(0, .0), sample(2000, 10.0), sample(4000, 20.0, 2))
        val values = reviewValues(points, channel, false)
        assertEquals(5.0, values[1])
        assertTrue(values[3].isNaN())
        assertTrue(reviewValues(points, channel + sample(2000, 2.0, 2), false)[2].isNaN())
        assertTrue(reviewValues(points, listOf(sample(0,.0), sample(16000,1.0)), false)[1].isNaN())
    }

    @Test fun gradeRequiresDistanceAndContinuousElevation() {
        val points = listOf(position(0, .0), position(1000,.00001), position(2000,.001))
        val samples = listOf(sample(0,10.0), sample(1000,10.0), sample(2000,21.12))
        val grades = reviewValues(points, samples, true)
        assertTrue(grades[1].isNaN())
        assertEquals(10.0, grades[2], .1)
        assertTrue(reviewValues(points, samples.dropLast(1) + sample(2000,21.12,2), true)[2].isNaN())
    }

    @Test fun clippingKeepsIdentityAndInterpolatesTheBoundary() {
        val positions = listOf(position(0,-10.0), position(1000,10.0))
        val lines = listOf(TrackLine("seg:1", positions.map { it.coordinate }.toImmutableList()))
        val pyramid = TilePyramid(ZoomRange(1,1), originColumn = 1, rows = 2)
        val parts = TrackMapLayer.measured(lines, pyramid, mapOf("seg:1" to doubleArrayOf(.0,1.0)))
        val part = parts.single()
        assertEquals("track:recorded:seg:1:0", part.path.id)
        assertEquals(.5, part.values.first(), 1e-8)
        assertEquals(1.0, part.values.last())
        assertTrue(part.path.clickable)
    }

    @Test fun frequentFixesKeepGradeVisibleBetweenBaselines() {
        val points = (0..10).map { position(it * 1000L, it * .00005) }
        val grades = reviewValues(points, listOf(sample(0,.0), sample(10000,5.56)), true)
        for (i in 4..10) assertEquals(10.0, grades[i], .1)
    }

    @Test fun gradeUsesTravelledDistanceAroundCorners() {
        val points = listOf(position(0,.0), position(1000,.0001), position(2000,.0))
        val values = reviewValues(points, listOf(sample(0,.0),sample(2000,2.224)), true)
        assertEquals(10.0, values.last(), .1)
    }

    @Test fun independentlyAlignedSeriesRejectsClockOverlapAndKeepsSamplesBeforeThinning() {
        val data = TrackMeasurements(listOf(101L, 3000L, 9000L))
        repeat(10_000) { data.add(sample(it.toLong(), (it % 4).toDouble())) }
        data.add(sample(2500, 7.0, 2))
        data.add(sample(3500, 8.0, 2))
        val result = data.snapshot()
        assertEquals(1.0, result[0]?.value)
        assertNull(result[1])
        assertEquals(.0, result[2]?.value)
    }

    @Test fun gradePaintCoversTheMeasuredWindowAndStopsAtRunBreaks() {
        val points = (0..4).map { position(it.toLong(), it * .0001) }
        val channel = listOf(sample(0,.0), sample(1,1.112), sample(2,2.224), sample(3,10.0,2), sample(4,11.0,2))
        val grade = reviewEdges(points, true) { channel[it.toInt()] }
        assertEquals(10.0, grade[0], .1)
        assertTrue(grade[4].isNaN())
        val metric = reviewEdges(points, false) { channel[it.toInt()] }
        assertTrue(metric[4].isNaN())
        assertEquals(10.0, metric[6])
        assertEquals(11.0, metric[7])
    }

    @Test fun boundaryTouchDoesNotCreateAnExtraPart() {
        val line = TrackLine("a", listOf(-10.0,.0,10.0).map { TrackCoordinate(.0,it) }.toImmutableList())
        val pyramid = TilePyramid(ZoomRange(1,1), originColumn = 1, rows = 2)
        val part = TrackMapLayer.measured(listOf(line), pyramid, mapOf("a" to doubleArrayOf(.0,.5,1.0))).single()
        assertEquals(2, part.path.points.size)
        assertEquals(.5, part.values.first())
    }
}

private fun reviewValues(positions: List<ReviewPoint>, samples: List<ChartPoint>, grade: Boolean): DoubleArray {
    val times = positions.map { it.time }.distinct().sorted()
    val aligned = TrackMeasurements(times)
    samples.forEach(aligned::add)
    val data = aligned.snapshot()
    return alignedValues(positions, grade) { data[times.binarySearch(it)] }
}

class TrackClockTest {
    @Test fun epochGapBetweenTwoExactFixesBreaksTheEdge() {
        val data = TrackMeasurements(listOf(0L, 16000L))
        data.add(ChartPoint("a",0L,.0,1))
        data.add(ChartPoint("b",16000L,1.0,1))
        val points = data.snapshot()
        assertNotEquals(points.first()?.run, points.last()?.run)
    }
}
