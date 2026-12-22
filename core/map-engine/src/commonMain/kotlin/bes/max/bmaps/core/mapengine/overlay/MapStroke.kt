/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.overlay

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.mir.*
import bes.max.mir.graphics.ScreenStroke
import bes.max.mir.graphics.StrokeProjection
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StrokeDiagnostics(val edges: Int, val reduced: Boolean, val fallback: Boolean, val micros: Long)

class MapStroke(
    internal val source: ScreenStroke,
    internal val fallback: List<MapPoint>,
    internal val simplify: Boolean = true,
) {
    private val status = MutableStateFlow(StrokeDiagnostics(0, false, false, 0))
    val diagnostics = status.asStateFlow()

    internal fun report(frame: MapStrokeFrame, fallback: Boolean) {
        status.value = StrokeDiagnostics(if (fallback) 0 else frame.projection?.edgeCount ?: 0,
            frame.reduced, fallback, frame.micros)
    }

    internal fun skipped() {
        status.value = StrokeDiagnostics(0, false, true, 0)
    }

    internal fun project(camera: MapCameraSnapshot, width: Int, height: Int, budget: Int): MapStrokeFrame {
        val start = TimeSource.Monotonic.markNow()
        val window = camera.visibleWindow
        val sx = width / (window.right - window.left)
        val sy = height / (window.bottom - window.top)
        if (!sx.isFinite() || !sy.isFinite() || width !in 1..65535 || height !in 1..65535)
            return MapStrokeFrame(null, false, 0, budget)
        val pose = Camera((window.left + window.right) * .5, (window.top + window.bottom) * .5,
            sx, camera.viewport.rotation)
        val view = SceneViewport(pose, width, height)
        val exact = if (simplify) null else source.project(view, .0, sy, budget)
        val result = exact ?: source.project(view, .35, sy, budget)
        return MapStrokeFrame(result, !simplify && exact == null, start.elapsedNow().inWholeMicroseconds, budget)
    }

    companion object {
        fun measured(path: MapPath, normalized: DoubleArray, style: MapStrokeStyle): MapPath {
            val geometry = PathGeometry(path.points.map { ScenePoint(it.x, it.y) })
            val channel = PathValues.vertices("value", normalized)
            val line = StyledPath(path.id, geometry, style.stroke, listOf(channel))
            return path.copy(stroke = MapStroke(ScreenStroke(line, .001), path.points))
        }
    }
}

class MapStrokeStyle(widthPx: Double, low: Int, middle: Int, high: Int, missing: Int) {
    internal val stroke = StrokeStyle(widthPx, StrokePaint.Gradient("value",
        ColorRamp(.0 to low, .5 to middle, 1.0 to high), missing))
}

internal class MapStrokeFrame(val projection: StrokeProjection?, val reduced: Boolean, val micros: Long, val budget: Int)
