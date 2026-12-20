/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import bes.max.bmaps.core.mapengine.MapPathTexture
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.mir.ColorRamp
import bes.max.mir.PathGeometry
import bes.max.mir.PathValues
import bes.max.mir.ScenePoint
import bes.max.mir.StrokePaint
import bes.max.mir.StrokeStyle
import bes.max.mir.StyledPath
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun LabOptions.useGradient() = gradient && preset == MirLabPreset.TRACK

internal fun labRouteValues(points: List<MapPoint>): DoubleArray {
    val distance = DoubleArray(points.size)
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val b = points[i]
        distance[i] = distance[i - 1] + hypot(b.x - a.x, b.y - a.y)
    }
    val total = distance.lastOrNull() ?: return distance
    if (total > 0) for (i in distance.indices) distance[i] /= total
    return distance
}

@Composable
internal fun rememberLabGradient(points: List<MapPoint>, enabled: Boolean): MapPathTexture? {
    if (!enabled) return null
    var texture by remember(points) { mutableStateOf<MapPathTexture?>(null) }
    LaunchedEffect(points) {
        texture = withContext(Dispatchers.Default) {
            val ramp = ColorRamp(0.0 to 0xff2258ed.toInt(), .5 to 0xff00c8a9.toInt(), 1.0 to 0xffff5934.toInt())
            val geometry = PathGeometry(points.map { ScenePoint(it.x, it.y) })
            val values = PathValues.vertices("distance", labRouteValues(points))
            val paint = StrokePaint.Gradient("distance", ramp, 0)
            MapPathTexture.prepare(StyledPath("route", geometry, StrokeStyle(7.0, paint), listOf(values)))
        }
    }
    return texture
}

internal fun MirLabScene.cursorFrame(time: Long, window: MapWindow?): MirLabVisible {
    val cursor = objectById(0, time)?.takeIf {
        window != null && it.position.x in window.left..window.right && it.position.y in window.top..window.bottom
    }
    val objects = listOfNotNull(cursor)
    return MirLabVisible(objects, emptyMap(), objects.size, 0)
}
