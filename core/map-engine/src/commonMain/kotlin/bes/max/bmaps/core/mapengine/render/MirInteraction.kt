/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import bes.max.bmaps.core.mapengine.MapController
import bes.max.bmaps.core.mapengine.MapInteractions
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MirPresentation
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.MapTiltGesture
import bes.max.bmaps.core.mapengine.camera.MirGestureRotation
import bes.max.bmaps.core.mapengine.camera.MirReleaseMotion
import bes.max.bmaps.core.mapengine.camera.MirTwist
import bes.max.bmaps.core.mapengine.camera.centerInside
import bes.max.bmaps.core.mapengine.camera.contains
import bes.max.bmaps.core.mapengine.camera.content
import bes.max.bmaps.core.mapengine.camera.mirGestureFling
import bes.max.bmaps.core.mapengine.camera.mirGestureViewport
import bes.max.bmaps.core.mapengine.camera.surfaceHeight
import bes.max.bmaps.core.mapengine.camera.withViewport
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.overlay.artworkTapDistanceSquared
import bes.max.bmaps.core.mapengine.overlay.hitPathTexture
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal fun mirScreenPosition(camera: MapCameraSnapshot, point: MapPoint): Offset {
    val window = camera.visibleWindow
    val px = (point.x - window.left) / (window.right - window.left) * camera.layout.width
    val py = (point.y - window.top) / (window.bottom - window.top) * camera.layout.height
    if (camera.viewport.rotation == 0.0 && camera.pitch == 0 && camera.terrain == null) return Offset(px.toFloat(), py.toFloat())
    val cx = camera.layout.width / 2.0
    val cy = camera.layout.height / 2.0
    val x = px - cx
    val y = py - cy
    val rotation = MirGestureRotation(camera.viewport.rotation)
    val rx = cx + rotation.c * x - rotation.s * y
    val ry = cy + rotation.s * x + rotation.c * y
    val view = camera.perspective ?: return Offset(rx.toFloat(), ry.toFloat())
    if (!rx.isFinite() || !ry.isFinite()) return Offset(-1e7f, -1e7f)
    val z = camera.surfaceHeight(point)
    val hit = view.project(bes.max.mir.ScenePoint(rx, ry), z) ?: return Offset(-1e7f, -1e7f)
    return Offset(hit.x.toFloat(), hit.y.toFloat())
}

internal fun mirTapPosition(camera: MapCameraSnapshot, pixel: Offset): MapPoint? {
    val window = camera.visibleWindow
    if (window.right <= window.left || window.bottom <= window.top) return null
    return camera.point(pixel.x.toDouble(), pixel.y.toDouble())
}

internal fun dispatchMapHold(camera: MapCameraSnapshot, pixel: Offset, onHold: (MapPoint) -> Unit) {
    mirTapPosition(camera, pixel)?.let(onHold)
}

internal fun mirMarkerBounds(camera: MapCameraSnapshot, marker: MapMarker, size: IntSize): Rect {
    val anchor = mirScreenPosition(camera, marker.position)
    val left = anchor.x - size.width / 2f
    val top = anchor.y - if (marker.anchor == MapMarkerAnchor.CENTER) size.height / 2f else size.height.toFloat()
    return Rect(left, top, left + size.width, top + size.height)
}

internal fun mirHitMarker(
    camera: MapCameraSnapshot, markers: List<MapMarker>, sizes: Map<String, IntSize>, pixel: Offset,
    touchRadiusPx: Float = 0f,
): MapMarker? {
    val frontToBack = markers.asReversed().asSequence()
    val compose = frontToBack.filter { marker ->
        if (marker.gpu) return@filter false
        val size = sizes[marker.id] ?: return@filter false
        mirMarkerBounds(camera, marker, size).contains(pixel)
    }.maxByOrNull { it.zIndex }
    if (compose != null) return compose

    val radius = MIR_PIN_SIZE / 2f
    var best: MapMarker? = null
    var bestDistance = touchRadiusPx * touchRadiusPx
    for (marker in markers.asReversed()) {
        if (!marker.gpu) continue
        val anchor = mirScreenPosition(camera, marker.position)
        val distance = if (marker.artwork != null) marker.artworkTapDistanceSquared(anchor, pixel) else {
            val centerY = if (marker.anchor == MapMarkerAnchor.CENTER) anchor.y else anchor.y - radius
            val dx = pixel.x - anchor.x
            val dy = pixel.y - centerY
            val square = dx * dx + dy * dy
            if (square < radius * radius) 0f else square
        }
        if (distance < bestDistance || distance == bestDistance && (best == null || marker.zIndex > best.zIndex)) {
            best = marker
            bestDistance = distance
        }
    }
    return best
}

internal fun mirHitPath(overlays: MirOverlayFrame, pixel: Offset, tolerance: Float): MapPath? {
    val strokeMargin = (tolerance.toDouble() - MIR_STROKE_RADIUS).coerceAtLeast(0.0)
    for (drawn in overlays.paths.asReversed()) {
        if (drawn.radius != null) {
            val r = if (drawn.path.dashOffsetPx == null) maxOf(tolerance, drawn.radius) else drawn.radius
            // A strip followed by its two caps is exactly a capsule.
            for (index in drawn.first until drawn.end step drawn.stride) {
                val xy = overlays.frame.draws[index].xy
                val x = (xy[0] + xy[6]) / 2
                val y = (xy[1] + xy[7]) / 2
                val dx = (xy[2] + xy[4]) / 2 - x
                val dy = (xy[3] + xy[5]) / 2 - y
                val length = dx * dx + dy * dy
                val t = if (length == 0f) 0f else (((pixel.x-x)*dx + (pixel.y-y)*dy) / length).coerceIn(0f,1f)
                if (kotlin.math.hypot(pixel.x-x-t*dx, pixel.y-y-t*dy) <= r) return drawn.path
            }
            continue
        }
        for (index in drawn.first until drawn.end) {
            val draw = overlays.frame.draws[index]
            if (draw.image === drawn.path.texture?.image) {
                if (draw.hitPathTexture(pixel, tolerance)) return drawn.path
                continue
            }
            val xy = draw.xy
            val margin = if (index >= drawn.strokeStart) strokeMargin else 0.0
            if (hitTriangle(xy, 0, 2, 4, pixel, margin) || hitTriangle(xy, 0, 4, 6, pixel, margin)) return drawn.path
        }
    }
    return null
}

private fun hitTriangle(xy: FloatArray, a: Int, b: Int, c: Int, pixel: Offset, margin: Double): Boolean {
    fun side(i: Int, j: Int, x: Double, y: Double): Double =
        (xy[j].toDouble() - xy[i]) * (y - xy[i + 1]) - (xy[j + 1].toDouble() - xy[i + 1]) * (x - xy[i])
    val winding = side(a, b, xy[c].toDouble(), xy[c + 1].toDouble())
    if (winding == 0.0) return false
    val x = pixel.x.toDouble()
    val y = pixel.y.toDouble()
    val ab = side(a, b, x, y)
    val bc = side(b, c, x, y)
    val ca = side(c, a, x, y)
    if (if (winding > 0) minOf(ab, bc, ca) >= 0 else maxOf(ab, bc, ca) <= 0) return true
    if (margin == 0.0) return false

    fun nearEdge(i: Int, j: Int): Boolean {
        val dx = xy[j].toDouble() - xy[i]
        val dy = xy[j + 1].toDouble() - xy[i + 1]
        val px = x - xy[i]
        val py = y - xy[i + 1]
        val t = ((px * dx + py * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        val gapX = px - t * dx
        val gapY = py - t * dy
        return gapX * gapX + gapY * gapY <= margin * margin
    }
    return nearEdge(a, b) || nearEdge(b, c) || nearEdge(c, a)
}

@Composable
internal fun mirInteractionModifier(
    camera: MapCameraSnapshot,
    interactions: MapInteractions,
    overlays: MirOverlayFrame,
    onOverlayClick: (String, MapPoint) -> Unit,
    controller: MapController,
    onGestureStart: () -> Unit,
    onLongPress: (MapPoint) -> Unit,
    onPan: () -> Unit,
    presentation: () -> MirPresentation?,
    onTap: (MapPoint) -> Unit,
    sizes: Map<String, IntSize>,
    submitted: (MirGraphicsFrame) -> Boolean,
    onPitch: ((Int) -> Unit)? = null,
): Modifier {
    val density = LocalDensity.current
    val touchRadius = if (interactions.expandMirPinTargets) with(density) { 24.dp.toPx() } else 0f
    val pathTolerance = with(density) { 8.dp.toPx() }
    val tap by rememberUpdatedState<(Offset) -> Unit> { pixel ->
        val marker = mirHitMarker(camera, overlays.markers, sizes, pixel, touchRadius)
        val point = mirTapPosition(camera, pixel)
        val path = if (point != null && (marker == null || marker.gpu)) mirHitPath(overlays, pixel, pathTolerance)
            else null
        if (marker != null && (path == null || marker.zIndex >= path.zIndex)) {
            onOverlayClick(marker.id, marker.position)
        } else if (point != null) {
            if (path == null) onTap(point)
            else if (path.stroke == null || submitted(overlays.frame)) onOverlayClick(path.id, point)
        }
    }
    val gestureStart by rememberUpdatedState(onGestureStart)
    val longPress by rememberUpdatedState(onLongPress)
    val pan by rememberUpdatedState(onPan)
    val currentScene by rememberUpdatedState(presentation)
    val changePitch by rememberUpdatedState(onPitch)
    return Modifier.pointerInput(camera.session, camera.generation, camera.layout, interactions, onPitch != null) {
        coroutineScope {
            var fling: Job? = null
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                // A frame may have arrived after the last composition and before this down.
                val scene = currentScene()?.takeIf { it.camera.session == camera.session } ?: return@awaitEachGesture
                var frame = scene.camera
                val publish = scene.move
                controller.beginGesture()
                fling?.cancel()
                gestureStart()
                val revision = controller.inputRevision
                val twist = MirTwist()
                val tilt = onPitch?.let { MapTiltGesture(viewConfiguration.touchSlop, size.height, frame.pitch) }
                val adaptive = controller.adaptiveInertia.value
                val motion = if (adaptive) MirReleaseMotion(down.uptimeMillis) else null
                val tracker = if (adaptive) null else VelocityTracker()
                var travel = Offset.Zero
                tracker?.addPosition(down.uptimeMillis, travel)
                var handedOff = false
                var transforming = false
                var held = false
                var remaining = viewConfiguration.longPressTimeoutMillis
                try {
                    while (true) {
                        val event = if (transforming || held) awaitPointerEvent()
                            else withTimeoutOrNull(remaining) { awaitPointerEvent() }
                        if (controller.inputRevision != revision) break
                        if (event == null) {
                            held = true
                            dispatchMapHold(frame, down.position, longPress)
                            continue
                        }
                        if (event.changes.any { it.isConsumed }) break
                        if (tilt != null && tilt.intercept(event) { changePitch?.invoke(it) }) {
                            if (tilt.waiting) held = true else transforming = true
                            if (event.changes.none { it.pressed }) break
                            continue
                        }
                        val primary = event.changes.first()
                        if (event.changes.none { it.pressed }) {
                            val angle = frame.viewport.rotation
                            if (interactions.rotation && transforming && angle != 0.0 && (angle < 2 || angle > 358)) {
                                frame = frame.withViewport(frame.viewport.copy(rotation = 0.0))
                                publish(frame.viewport)
                            }
                            if (!held && !transforming && (primary.position - down.position).getDistance() <= viewConfiguration.touchSlop) {
                                primary.consume()
                                tap(primary.position)
                            }
                            if (interactions.pan && (transforming || frame.viewport.center !in frame.pyramid.content) &&
                                controller.inputRevision == revision
                            ) {
                                val speed = if (transforming) {
                                    val limit = viewConfiguration.maximumFlingVelocity
                                    motion?.release(primary.uptimeMillis, limit) ?: run {
                                        checkNotNull(tracker).addPosition(primary.uptimeMillis, travel)
                                        val velocity = tracker.calculateVelocity(Velocity(limit, limit))
                                        Offset(velocity.x, velocity.y)
                                    }
                                } else Offset.Zero
                                fling = launch(start = CoroutineStart.UNDISPATCHED) {
                                    mirGestureFling(frame, interactions, speed, { withFrameNanos { it } },
                                        { controller.inputRevision == revision },
                                        adaptiveDensity = density.density.takeIf { adaptive },
                                        move = publish)
                                }
                                handedOff = true
                            }
                            break
                        }
                        remaining = viewConfiguration.longPressTimeoutMillis - (primary.uptimeMillis - down.uptimeMillis)
                        val multiple = event.changes.count { it.pressed } > 1
                        val moved = (primary.position - down.position).getDistance() > viewConfiguration.touchSlop
                        if (!transforming && !multiple && !moved) continue
                        val previous = if (!transforming && !multiple) down.position else event.calculateCentroid(useCurrent = false)
                        val current = event.calculateCentroid(useCurrent = true)
                        if (!transforming) {
                            transforming = true
                            pan()
                        }
                        if (previous == Offset.Unspecified || current == Offset.Unspecified) continue
                        // Integrate shared-pointer deltas so finger changes cannot inject velocity.
                        travel += current - previous
                        tracker?.addPosition(primary.uptimeMillis, travel)
                        motion?.sample(primary.uptimeMillis, travel, event.changes.size == 1)
                        val rotation = if (interactions.rotation) twist.delta(event.calculateRotation()) else 0f
                        val next = mirGestureViewport(frame, interactions, previous, current, event.calculateZoom(), rotation)
                        if (next != frame.viewport) {
                            frame = frame.withViewport(next)
                            publish(next)
                        }
                        event.changes.forEach { it.consume() }
                    }
                } finally {
                    if (!handedOff && frame.viewport.center !in frame.pyramid.content && controller.inputRevision == revision) {
                        publish(frame.viewport.centerInside(frame.pyramid.content))
                    }
                }
            }
        }
    }
}
