/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.ui.geometry.Offset
import bes.max.mir.Camera
import bes.max.mir.SceneBounds
import bes.max.mir.centerInside
import bes.max.mir.elasticAxis
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private val pyramidBounds = SceneBounds(0.0, 0.0, 1.0, 1.0)

internal fun MapViewport.centerInside(): MapViewport {
    if (center.isValid) return this
    val bounded = pyramidBounds.centerInside(Camera(center.x, center.y, scale, rotation))
    return copy(center = MapPoint(bounded.centerX, bounded.centerY))
}

internal class MirTwist {
    private var accumulated = 0f
    private var active = false

    fun delta(degrees: Float): Float {
        if (!degrees.isFinite()) return 0f
        if (active) return degrees
        accumulated += degrees
        if (abs(accumulated) < 4f) return 0f
        active = true
        return accumulated
    }
}

internal class MirGestureRotation(degrees: Double) {
    private val radians = degrees * (kotlin.math.PI / 180.0)
    val c = cos(radians)
    val s = sin(radians)

    fun inverseX(x: Double, y: Double) = c * x + s * y
    fun inverseY(x: Double, y: Double) = c * y - s * x
}

internal fun mirGestureViewport(
    camera: MapCameraSnapshot, interactions: MapInteractions, previous: Offset, current: Offset,
    zoom: Float, rotation: Float = 0f,
): MapViewport {
    val viewport = camera.viewport
    val width = camera.layout.width
    val height = camera.layout.height
    if (width <= 0 || height <= 0) return viewport
    val scale = if (interactions.zoom && camera.zoomEnabled && zoom.isFinite() && zoom > 0) {
        (viewport.scale * zoom).coerceIn(camera.minScale, camera.maxScale)
    } else viewport.scale
    val angle = if (interactions.rotation && rotation.isFinite() && rotation != 0f) {
        ((viewport.rotation + rotation) % 360.0 + 360.0) % 360.0
    } else viewport.rotation
    val destination = if (interactions.pan) current else previous
    if (scale == viewport.scale && destination == previous && angle == viewport.rotation) return viewport

    val before = MirGestureRotation(viewport.rotation)
    val after = if (angle == viewport.rotation) before else MirGestureRotation(angle)
    val x = previous.x - width / 2.0
    val y = previous.y - height / 2.0
    val dx = destination.x - width / 2.0
    val dy = destination.y - height / 2.0
    val ratio = viewport.scale / scale
    val window = camera.visibleWindow
    val elastic = interactions.elasticOverscroll && interactions.pan &&
        interactions.cameraBounds == MapCameraBounds.CenterInside
    fun center(origin: Double, units: Double, delta: Double, extent: Double): Double {
        if (ratio == 1.0 && before === after && abs(delta) < 1e-10) return origin
        if (elastic) {
            val limit = minOf(.25, minOf(width, height) * .12 * units * ratio)
            return elasticAxis(origin, delta * units, 0.0, 1.0, limit)
        }
        if (interactions.cameraBounds == MapCameraBounds.CenterInside) return origin + delta * units
        val halfSpan = extent * units * ratio / 2.0
        val margin = minOf(halfSpan, 1.0 - halfSpan).coerceAtLeast(0.0)
        return (origin + delta * units).coerceIn(margin, 1.0 - margin)
    }
    // Undo each screen rotation before converting pixels to the two different window units.
    val next = MapPoint(
        center(viewport.center.x, (window.right - window.left) / width,
            before.inverseX(x, y) - after.inverseX(dx, dy) * ratio, abs(after.c) * width + abs(after.s) * height),
        center(viewport.center.y, (window.bottom - window.top) / height,
            before.inverseY(x, y) - after.inverseY(dx, dy) * ratio, abs(after.s) * width + abs(after.c) * height),
    )
    val result = MapViewport(next, scale, angle)
    return if (elastic) result else result.centerInside()
}

internal suspend fun mirGestureFling(
    camera: MapCameraSnapshot, interactions: MapInteractions, velocity: Offset,
    nextFrame: suspend () -> Long, move: (MapViewport) -> Unit,
) {
    if (!interactions.pan) return
    val start = camera.viewport
    val settled = start.centerInside()
    var returning = start != settled
    var speed = velocity.takeIf { it.getDistance().isFinite() && it.getDistance() >= 50f } ?: Offset.Zero
    if (!returning && speed == Offset.Zero) return
    val hard = interactions.copy(elasticOverscroll = false)
    var frame = camera.withViewport(settled)
    val begin = nextFrame()
    var last = begin
    val decay = 5.0
    while (returning || speed.getDistance() > 10f) {
        val now = nextFrame()
        val seconds = (now - last) / 1e9
        if (seconds <= 0.0) continue
        last = now
        val factor = exp(-decay * seconds)
        val delta = speed * ((1.0 - factor) / decay).toFloat()
        val next = mirGestureViewport(frame, hard, Offset.Zero, delta, 1f)
        if (next == frame.viewport) {
            if (!returning) return
            speed = Offset.Zero
        } else {
            frame = frame.withViewport(next)
            speed *= factor.toFloat()
        }
        // Decay only the displacement past the edge. A tangential fling keeps its momentum.
        val t = ((now - begin) / 220_000_000.0).coerceIn(0.0, 1.0)
        returning = returning && t < 1.0
        if (returning) {
            val weight = (1 - t) * (1 - t) * (1 - t)
            move(next.copy(center = MapPoint(
                next.center.x + (start.center.x - settled.center.x) * weight,
                next.center.y + (start.center.y - settled.center.y) * weight,
            )))
        } else move(next)
    }
}

internal fun MapCameraSnapshot.withViewport(next: MapViewport): MapCameraSnapshot {
    val ratio = viewport.scale / next.scale
    fun x(edge: Double) = next.center.x + (edge - viewport.center.x) * ratio
    fun y(edge: Double) = next.center.y + (edge - viewport.center.y) * ratio
    return copy(viewport = next, visibleWindow = MapWindow(
        x(visibleWindow.left), y(visibleWindow.top), x(visibleWindow.right), y(visibleWindow.bottom),
    ))
}
