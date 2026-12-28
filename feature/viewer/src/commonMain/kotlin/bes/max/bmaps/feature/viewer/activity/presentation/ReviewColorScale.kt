/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bmaps.feature.viewer.generated.resources.Res
import bmaps.feature.viewer.generated.resources.history_elevation

internal val ReviewSeries.supportsGrade: Boolean get() = metric == Res.string.history_elevation

internal fun ReviewSeries.colorScale(mode: TrackColor): ReviewColorScale? =
    if (mode == TrackColor.Plain || points.isEmpty()) null
    else ReviewColorScale(this, mode == TrackColor.Grade && supportsGrade)

internal class ReviewColorScale(private val series: ReviewSeries, private val grade: Boolean) {
    val low = if (grade) -15.0 else series.points.minOf { it.value }
    val high = if (grade) 15.0 else series.points.maxOf { it.value }
    val unit = if (grade) "%" else series.unit

    fun edges(positions: List<ReviewPoint>): Map<String, DoubleArray> {
        val measurements = buildMap<Long, ChartPoint>(series.measurements.size) {
            for (point in series.measurements) if (point != null) put(point.time, point)
        }
        return positions.groupBy { it.segment }.mapValues { (_, points) ->
            val values = reviewEdges(points, grade, measurements::get)
            for (index in values.indices) values[index] = normalize(values[index])
            values
        }
    }

    private fun normalize(value: Double): Double = when {
        !value.isFinite() -> Double.NaN
        high == low -> .5
        else -> ((value - low) / (high - low)).coerceIn(.0, 1.0)
    }
}
