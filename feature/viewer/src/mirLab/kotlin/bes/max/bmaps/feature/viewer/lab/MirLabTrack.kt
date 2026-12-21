/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.runtime.*
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.mir.PathGeometry
import bes.max.mir.ScenePoint
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal enum class LabTrackSize(val vertices: Int) {
    ORIGINAL(5), TEN_THOUSAND(10_000), HUNDRED_THOUSAND(100_000), MILLION(1_000_000),
}

internal class LabTrack(val sourceCount: Int, val points: List<MapPoint>, val values: DoubleArray,
    val geometry: PathGeometry = PathGeometry(points.map { ScenePoint(it.x, it.y) }),
    val distances: DoubleArray = values,
)

private val original = MirLabScene.DEFAULT_ROUTE.let { LabTrack(it.size, it, labRouteValues(it)) }

@Composable
internal fun rememberLabTrack(size: LabTrackSize): LabTrack {
    var track by remember(size) { mutableStateOf(original) }
    if (size != LabTrackSize.ORIGINAL) LaunchedEffect(size) {
        track = withContext(Dispatchers.Default) { prepareLabTrack(size) }
    }
    return track
}

// Keep a bounded fallback for frames where the stroke cannot be admitted.
internal suspend fun prepareLabTrack(size: LabTrackSize): LabTrack {
    if (size == LabTrackSize.ORIGINAL) return original
    val context = currentCoroutineContext()
    val legs = original.points.lastIndex
    val edges = size.vertices - 1
    val xy = DoubleArray(size.vertices * 2)
    val distances = DoubleArray(size.vertices)
    xy[0] = original.points.first().x
    xy[1] = original.points.first().y
    val samples = 256
    val points = ArrayList<MapPoint>(legs * samples + 1)
    val values = DoubleArray(legs * samples + 1)
    points.add(original.points.first())
    var distance = 0.0
    var count = 1
    for (leg in 0 until legs) {
        val a = original.points[leg]
        val b = original.points[leg + 1]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val steps = (leg + 1) * edges / legs - leg * edges / legs
        var x = a.x
        var y = a.y
        var sample = 1
        for (i in 1..steps) {
            if (i % 1024 == 0) context.ensureActive()
            val t = i.toDouble() / steps
            val wave = .04 * sin(8 * PI * t) + .014 * sin(22 * PI * t) +
                (if (steps >= 20_000) .009 * sin(52 * PI * t) else .0) +
                (if (steps >= 200_000) .004 * sin(126 * PI * t) else .0)
            val nextX = if (i == steps) b.x else a.x + dx * t - dy * wave
            val nextY = if (i == steps) b.y else a.y + dy * t + dx * wave
            distance += hypot(nextX - x, nextY - y)
            x = nextX
            y = nextY
            xy[2 * count] = x
            xy[2 * count + 1] = y
            distances[count] = distance
            count++
            if (i == sample * steps / samples) {
                values[points.size] = distance
                points.add(MapPoint(x, y))
                sample++
            }
        }
    }
    for (i in values.indices) values[i] /= distance
    for (i in distances.indices) distances[i] /= distance
    return LabTrack(count, points, values, PathGeometry.packed(xy), distances)
}
