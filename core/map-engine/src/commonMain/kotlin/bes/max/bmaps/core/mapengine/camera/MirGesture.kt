/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.camera

import bes.max.bmaps.core.mapengine.MapCameraBounds
import bes.max.bmaps.core.mapengine.MapInteractions
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.TilePyramid
import androidx.compose.ui.geometry.Offset
import bes.max.mir.Camera
import bes.max.mir.FlingTrajectory
import bes.max.mir.SceneBounds
import bes.max.mir.centerInside
import bes.max.mir.elasticAxis
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private val pyramidBounds = SceneBounds(0.0, 0.0, 1.0, 1.0)

internal val TilePyramid.content: MapWindow get() = contentBounds ?: fullContent
private val fullContent = MapWindow(0.0, 0.0, 1.0, 1.0)

internal operator fun MapWindow.contains(point: MapPoint) =
    point.x in left..right && point.y in top..bottom

internal fun MapViewport.centerInside(bounds: MapWindow = fullContent): MapViewport {
    if (center in bounds) return this
    val limits = if (bounds === fullContent) pyramidBounds else SceneBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
    val bounded = limits.centerInside(Camera(center.x, center.y, scale, rotation))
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
    val view = camera.perspective
    fun ground(pixel: Offset) = view?.ground(bes.max.mir.ScenePoint(pixel.x.toDouble(),pixel.y.toDouble()))
    val from = ground(previous)
    val to = ground(destination)
    if (view != null && (from == null || to == null)) return viewport
    val x = (from?.x ?: previous.x.toDouble()) - width / 2.0
    val y = (from?.y ?: previous.y.toDouble()) - height / 2.0
    val dx = (to?.x ?: destination.x.toDouble()) - width / 2.0
    val dy = (to?.y ?: destination.y.toDouble()) - height / 2.0
    val ratio = viewport.scale / scale
    val window = camera.visibleWindow
    val elastic = interactions.elasticOverscroll && interactions.pan &&
        interactions.cameraBounds == MapCameraBounds.CenterInside
    val bounds = camera.pyramid.content
    fun center(origin: Double, units: Double, delta: Double, extent: Double, low: Double, high: Double): Double {
        if (ratio == 1.0 && before === after && abs(delta) < 1e-10) return origin
        if (elastic) {
            val limit = minOf(.25, minOf(width, height) * .12 * units * ratio)
            return elasticAxis(origin, delta * units, low, high, limit)
        }
        if (interactions.cameraBounds == MapCameraBounds.CenterInside) return origin + delta * units
        val halfSpan = extent * units * ratio / 2.0
        val margin = minOf(halfSpan, 1.0 - halfSpan).coerceAtLeast(0.0)
        return (origin + delta * units).coerceIn(margin, 1.0 - margin)
    }
    // Undo each screen rotation before converting pixels to the two different window units.
    val next = MapPoint(
        center(viewport.center.x, (window.right - window.left) / width,
            before.inverseX(x, y) - after.inverseX(dx, dy) * ratio, abs(after.c) * width + abs(after.s) * height, bounds.left, bounds.right),
        center(viewport.center.y, (window.bottom - window.top) / height,
            before.inverseY(x, y) - after.inverseY(dx, dy) * ratio, abs(after.s) * width + abs(after.c) * height, bounds.top, bounds.bottom),
    )
    val result = MapViewport(next, scale, angle)
    return if (elastic) result else result.centerInside(bounds)
}

internal suspend fun mirGestureFling(
    camera: MapCameraSnapshot, interactions: MapInteractions, velocity: Offset,
    nextFrame: suspend () -> Long, move: (MapViewport) -> Unit,
) {
    mirGestureFling(camera, interactions, velocity, nextFrame, { true }, move = move)
}

internal suspend fun mirGestureFling(
    camera: MapCameraSnapshot, interactions: MapInteractions, velocity: Offset,
    nextFrame: suspend () -> Long, ownsCamera: () -> Boolean,
    adaptiveDensity: Float? = null, move: (MapViewport) -> Unit,
) {
    if (!interactions.pan) return
    var displayed = camera.viewport
    try {
        animateRelease(camera, interactions, velocity, nextFrame, adaptiveDensity) {
            if (!ownsCamera()) throw kotlinx.coroutines.CancellationException()
            displayed = it
            move(it)
        }
    } finally {
        if (displayed.center !in camera.pyramid.content && ownsCamera()) move(displayed.centerInside(camera.pyramid.content))
    }
}

private suspend fun animateRelease(
    camera: MapCameraSnapshot, interactions: MapInteractions, velocity: Offset,
    nextFrame: suspend () -> Long, adaptiveDensity: Float?, move: (MapViewport) -> Unit,
) {
    val start = camera.viewport
    var speed = velocity.takeIf { it.getDistance().isFinite() && it.getDistance() >= 50f } ?: Offset.Zero
    if (start.center in camera.pyramid.content && speed == Offset.Zero) return
    val hard = interactions.copy(elasticOverscroll = false)
    var frame = camera
    val begin = nextFrame()
    var last = begin
    val decay = 5.0
    val density = adaptiveDensity?.toDouble() ?: 1.0
    val releaseSpeed = speed.getDistance().toDouble()
    val trajectory = if (adaptiveDensity != null && releaseSpeed > 0) FlingTrajectory(releaseSpeed / density) else null
    var distance = 0.0
    while (frame.viewport.center !in camera.pyramid.content || speed.getDistance() > 10f) {
        val now = nextFrame()
        val seconds = (now - last) / 1e9
        if (seconds <= 0.0) continue
        last = now
        val delta = if (trajectory == null) {
            val factor = exp(-decay * seconds)
            val step = speed * ((1.0 - factor) / decay).toFloat()
            speed *= factor.toFloat()
            step
        } else {
            val elapsed = (now - begin) / 1e9
            val travel = trajectory.distanceAt(elapsed) * density
            val step = velocity * ((travel - distance) / releaseSpeed).toFloat()
            distance = travel
            if (elapsed >= trajectory.durationSeconds) speed = Offset.Zero
            step
        }
        val next = if (frame.viewport.center in camera.pyramid.content) {
            val pivot = if (frame.pitch == 0) Offset.Zero else Offset(frame.layout.width*.5f,frame.layout.height*.5f)
            mirGestureViewport(frame, hard, pivot, pivot + delta, 1f)
        } else {
            val t = ((now - begin) / 220_000_000.0).coerceIn(0.0, 1.0)
            val weight = (1 - t) * (1 - t) * (1 - t)
            frame.returningViewport(start.center, delta, weight)
        }
        if (next == frame.viewport && next.center in camera.pyramid.content) return
        move(next)
        frame = frame.withViewport(next)
    }
}

private fun MapCameraSnapshot.returningViewport(start: MapPoint, delta: Offset, weight: Double): MapViewport {
    val axes = MirGestureRotation(viewport.rotation)
    val dx = delta.x.toDouble()
    val dy = delta.y.toDouble()
    val window = visibleWindow
    // Use the faster inward movement on each axis. Summing both would accelerate a reversing fling.
    val bounds = pyramid.content
    fun axis(initial: Double, current: Double, motion: Double, low: Double, high: Double): Double {
        val target = current + motion
        return when {
            current < low -> maxOf(low + (initial - low) * weight, target).coerceAtMost(high)
            current > high -> minOf(high + (initial - high) * weight, target).coerceAtLeast(low)
            else -> target.coerceIn(low, high)
        }
    }
    return viewport.copy(center = MapPoint(
        axis(start.x, viewport.center.x, -axes.inverseX(dx, dy) * (window.right - window.left) / layout.width, bounds.left, bounds.right),
        axis(start.y, viewport.center.y, -axes.inverseY(dx, dy) * (window.bottom - window.top) / layout.height, bounds.top, bounds.bottom),
    ))
}

internal fun MapCameraSnapshot.withViewport(next: MapViewport): MapCameraSnapshot {
    val ratio = viewport.scale / next.scale
    fun x(edge: Double) = next.center.x + (edge - viewport.center.x) * ratio
    fun y(edge: Double) = next.center.y + (edge - viewport.center.y) * ratio
    return copy(viewport = next, visibleWindow = MapWindow(
        x(visibleWindow.left), y(visibleWindow.top), x(visibleWindow.right), y(visibleWindow.bottom),
    ))
}

internal class MirReleaseMotion(downMillis: Long) {
    private val times = LongArray(32)
    private val points = LongArray(32)
    private var start = 0
    private var count = 0
    private var lastMove = downMillis

    init { sample(downMillis, Offset.Zero, true) }

    fun sample(time: Long, point: Offset, single: Boolean) {
        if (!single) {
            count = 0
            return
        }
        if (count > 0) {
            val end = (start + count - 1) % times.size
            val previous = Offset(points[end])
            if (point == previous || time < times[end]) return
            val delta = point - previous
            val direction = previous - Offset(points[start])
            if (delta.x * direction.x + delta.y * direction.y < 0 || time - times[end] > 96) {
                start = end
                count = if (time - times[end] > 96) 0 else 1
            }
            if (time == times[end]) count--
        }
        while (count > 0 && (count == times.size || time - times[start] > 96)) {
            start = (start + 1) % times.size
            count--
        }
        val index = (start + count++) % times.size
        times[index] = time
        points[index] = point.packedValue
        lastMove = time
    }

    fun release(upMillis: Long, limit: Float): Offset {
        val span = lastMove - times[start]
        if (count < 2 || span < 8 || upMillis - lastMove !in 0L..40L) return Offset.Zero
        val delta = Offset(points[(start + count - 1) % times.size]) - Offset(points[start])
        val speed = delta * (1000f / span)
        return Offset(speed.x.coerceIn(-limit, limit), speed.y.coerceIn(-limit, limit))
    }
}
