/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bmaps.feature.viewer.generated.resources.*
import kotlin.test.*
import kotlinx.collections.immutable.toImmutableList

class ReviewColorScaleTest {
    private val first = ChartPoint("a", 0, 10.0, 1)
    private val last = ChartPoint("b", 1000, 30.0, 1)
    private val series = ReviewSeries(
        "speed", Res.string.history_speed, "sensor", "km/h",
        listOf(first, last).toImmutableList(), 2, "10", "30", "20",
        listOf(first, last).toImmutableList(),
    )
    private val points = listOf(
        ReviewPoint("a", 0, TrackCoordinate(.0, .0), "one"),
        ReviewPoint("b", 1000, TrackCoordinate(.0, .001), "one"),
    )

    @Test
    fun plainAndEmptyChannelsHaveNoScale() {
        assertNull(series.colorScale(TrackColor.Plain))
        assertNull(series.copy(points = emptyList<ChartPoint>().toImmutableList()).colorScale(TrackColor.Measurement))
    }

    @Test
    fun repeatedTimesInSeparateSegmentsUseTheSameMeasurements() {
        val scale = assertNotNull(series.colorScale(TrackColor.Measurement))
        val values = scale.edges(points + points.map { it.copy(segment = "two") })
        assertEquals("km/h", scale.unit)
        assertContentEquals(doubleArrayOf(.0, 1.0), values["one"])
        assertContentEquals(values["one"], values["two"])
    }

    @Test
    fun segmentSubsetUsesMeasurementTimesInsteadOfLocalIndices() {
        val earlier = first.copy(time = -1000L, value = 20.0)
        val full = series.copy(measurements = listOf(earlier, first, last).toImmutableList())
        val scale = assertNotNull(full.colorScale(TrackColor.Measurement))
        assertContentEquals(doubleArrayOf(.0, 1.0), scale.edges(points)["one"])
    }

    @Test
    fun constantChannelUsesMidpointAndMissingEdgesStayUncolored() {
        val constant = series.copy(points = listOf(first).toImmutableList(),
            measurements = listOf(first, last.copy(value = first.value)).toImmutableList())
        val scale = assertNotNull(constant.colorScale(TrackColor.Measurement))
        val values = scale.edges(points + points.last().copy(time = 2000)).getValue("one")
        assertContentEquals(doubleArrayOf(.5, .5, Double.NaN, Double.NaN), values)
    }

    @Test
    fun missingMeasurementBreaksBothAdjacentEdges() {
        val missing = series.copy(measurements = listOf(first, null, last.copy(time = 2000)).toImmutableList())
        val scale = assertNotNull(missing.colorScale(TrackColor.Measurement))
        val values = scale.edges(points + points.last().copy(time = 2000)).getValue("one")
        assertContentEquals(DoubleArray(4) { Double.NaN }, values)
    }

    @Test
    fun descendingGradeAndMeasurementsSaturateAtScaleLimits() {
        val descending = series.copy(measurements = listOf(
            first.copy(value = 50.0), last.copy(value = -10.0)
        ).toImmutableList())
        val elevation = descending.copy(metric = Res.string.history_elevation)
        val grade = assertNotNull(elevation.colorScale(TrackColor.Grade))
        val speed = assertNotNull(descending.colorScale(TrackColor.Measurement))
        assertContentEquals(doubleArrayOf(.0, .0), grade.edges(points)["one"])
        assertContentEquals(doubleArrayOf(1.0, .0), speed.edges(points)["one"])
    }

    @Test
    fun gradeClampsSteepElevationsAndNeverAppliesToSpeed() {
        val elevation = series.copy(metric = Res.string.history_elevation)
        val scale = assertNotNull(elevation.colorScale(TrackColor.Grade))
        assertEquals("%", scale.unit)
        assertEquals(-15.0, scale.low)
        assertEquals(15.0, scale.high)
        assertContentEquals(doubleArrayOf(1.0, 1.0), scale.edges(points)["one"])
        assertEquals("km/h", series.colorScale(TrackColor.Grade)?.unit)
    }
}
