/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import kotlin.math.*
import kotlinx.collections.immutable.toImmutableList

internal enum class TrackColor { Plain, Measurement, Grade }

private const val MAX_INTERVAL = 15_000L

// The sorted, distinct times belong to displayed fixes. The chart may discard the
// original measurements later. Overlapping intervals have no unambiguous reading.
internal class TrackMeasurements(private val times: List<Long>) {
    private val values = arrayOfNulls<ChartPoint>(times.size)
    private val seen = BooleanArray(times.size)
    private var previous: ChartPoint? = null
    private var interval = 0

    fun add(point: ChartPoint) {
        val last = previous
        previous = point
        if (times.isEmpty()) return
        val continuous = last != null && last.run == point.run && point.time - last.time in 1..MAX_INTERVAL
        if (!continuous) interval++
        val start = if (continuous) checkNotNull(last).time + 1 else point.time
        var index = times.binarySearch(start).let { if (it >= 0) it else -it - 1 }
        while (index < times.size && times[index] <= point.time) {
            val time = times[index]
            values[index] = when {
                seen[index] -> null
                time == point.time -> point.copy(run = interval)
                else -> {
                    val a = checkNotNull(last)
                    val t = (time - a.time).toDouble() / (point.time - a.time)
                    point.copy(run = interval, time = time, value = a.value * (1 - t) + point.value * t)
                }
            }
            seen[index++] = true
        }
    }

    fun snapshot() = values.toList().toImmutableList()
}

// Keep independent values at both ends of a break. A completed grade window
// paints the distance that produced the measurement, including its first edge.
internal fun reviewEdges(positions: List<ReviewPoint>, grade: Boolean, measure: (Long) -> ChartPoint?): DoubleArray {
    val edges = DoubleArray(max(0, positions.lastIndex * 2)) { Double.NaN }
    alignedValues(positions, grade, edges, measure)
    return edges
}

internal fun alignedValues(positions: List<ReviewPoint>, grade: Boolean, edges: DoubleArray? = null,
    measure: (Long) -> ChartPoint?): DoubleArray {
    val result = DoubleArray(positions.size) { Double.NaN }
    var previous: ChartPoint? = null
    var distance = .0
    var height = .0
    var anchor = 0
    for ((i, position) in positions.withIndex()) {
        val point = measure(position.time)
        val last = previous
        previous = point
        if (point == null) continue
        val continuous = last != null && last.run == point.run && point.time > last.time &&
            position.segment == positions[i - 1].segment
        if (!continuous) {
            distance = .0
            height = point.value
            anchor = i
            if (!grade) result[i] = point.value
        } else if (!grade) {
            result[i] = point.value
            edges?.set(2 * i - 2, result[i - 1])
            edges?.set(2 * i - 1, point.value)
        } else {
            distance += horizontalMeters(positions[i - 1].coordinate, position.coordinate)
            if (distance >= 20) {
                result[i] = (point.value - height) * 100 / distance
                edges?.fill(result[i], 2 * anchor, 2 * i)
                anchor = i
                distance = .0
                height = point.value
            } else result[i] = result[i - 1]
        }
    }
    return result
}

private fun horizontalMeters(a: TrackCoordinate, b: TrackCoordinate): Double {
    val radians = PI / 180
    val dy = sin((b.latitude - a.latitude) * radians / 2)
    val dx = sin((b.longitude - a.longitude) * radians / 2)
    val h = dy * dy + cos(a.latitude * radians) * cos(b.latitude * radians) * dx * dx
    return 12_742_000 * asin(sqrt(h.coerceIn(.0, 1.0)))
}
