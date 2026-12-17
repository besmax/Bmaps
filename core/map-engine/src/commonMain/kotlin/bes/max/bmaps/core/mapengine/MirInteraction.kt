/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal fun mirScreenPosition(camera: MapCameraSnapshot, point: MapPoint): Offset {
    val window = camera.visibleWindow
    return Offset(
        ((point.x - window.left) / (window.right - window.left) * camera.layout.width).toFloat(),
        ((point.y - window.top) / (window.bottom - window.top) * camera.layout.height).toFloat(),
    )
}

internal fun mirTapPosition(camera: MapCameraSnapshot, pixel: Offset): MapPoint? {
    val window = camera.visibleWindow
    if (window.right <= window.left || window.bottom <= window.top) return null
    return camera.point(pixel.x.toDouble(), pixel.y.toDouble())
}

internal fun mirGestureViewport(
    camera: MapCameraSnapshot, interactions: MapInteractions, previous: Offset, current: Offset, zoom: Float,
): MapViewport {
    val viewport = camera.viewport
    if (camera.layout.width <= 0 || camera.layout.height <= 0 || !zoom.isFinite() || zoom <= 0) return viewport
    val scale = if (interactions.zoom && camera.zoomEnabled) {
        (viewport.scale * zoom).coerceIn(camera.minScale, camera.maxScale)
    } else viewport.scale
    val destination = if (interactions.pan) current else previous
    if (scale == viewport.scale && destination == previous) return viewport
    val ratio = viewport.scale / scale
    val window = camera.visibleWindow
    fun center(origin: Double, span: Double, size: Int, from: Float, to: Float): Double {
        if (ratio == 1.0 && from == to) return origin
        val half = size / 2.0
        val target = origin + ((from - half) - (to - half) * ratio) * span / size
        val halfSpan = span * ratio / 2.0
        // The smaller extent slides inside the larger one. Bmaps centers remain normalized.
        val margin = minOf(halfSpan, 1.0 - halfSpan).coerceAtLeast(0.0)
        return target.coerceIn(margin, 1.0 - margin)
    }
    return MapViewport(MapPoint(
        center(viewport.center.x, window.right - window.left, camera.layout.width, previous.x, destination.x),
        center(viewport.center.y, window.bottom - window.top, camera.layout.height, previous.y, destination.y),
    ), scale)
}

private fun MapCameraSnapshot.withViewport(next: MapViewport): MapCameraSnapshot {
    val ratio = viewport.scale / next.scale
    fun x(edge: Double) = next.center.x + (edge - viewport.center.x) * ratio
    fun y(edge: Double) = next.center.y + (edge - viewport.center.y) * ratio
    return copy(viewport = next, visibleWindow = MapWindow(
        x(visibleWindow.left), y(visibleWindow.top), x(visibleWindow.right), y(visibleWindow.bottom),
    ))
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
        for (index in drawn.first until drawn.end) {
            val xy = overlays.frame.draws[index].xy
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
internal fun MirInteraction(
    camera: MapCameraSnapshot,
    interactions: MapInteractions,
    overlays: MirOverlayFrame,
    onOverlayClick: (String, MapPoint) -> Unit,
    onGestureStart: () -> Unit,
    onLongPress: () -> Unit,
    onPan: () -> Unit,
    onViewport: (MapViewport) -> Unit,
    onTap: (MapPoint) -> Unit,
    markerContent: @Composable (MapMarker) -> Unit,
    modifier: Modifier,
) {
    val sizes = remember(camera.session, camera.generation) { mutableMapOf<String, IntSize>() }
    val density = LocalDensity.current
    val touchRadius = if (interactions.expandMirPinTargets) with(density) { 24.dp.toPx() } else 0f
    val pathTolerance = with(density) { 8.dp.toPx() }
    val tap by rememberUpdatedState<(Offset) -> Unit> { pixel ->
        val marker = mirHitMarker(camera, overlays.markers, sizes, pixel, touchRadius)
        val point = mirTapPosition(camera, pixel)
        val path = if (point != null && (marker == null || marker.gpu)) mirHitPath(overlays, pixel, pathTolerance) else null
        if (marker != null && (path == null || marker.zIndex >= path.zIndex)) {
            onOverlayClick(marker.id, marker.position)
        } else if (point != null) {
            if (path != null) onOverlayClick(path.id, point) else onTap(point)
        }
    }
    val latestCamera by rememberUpdatedState(camera)
    val gestureStart by rememberUpdatedState(onGestureStart)
    val longPress by rememberUpdatedState(onLongPress)
    val pan by rememberUpdatedState(onPan)
    val viewportChanged by rememberUpdatedState(onViewport)
    val gestures = Modifier.pointerInput(camera.session, camera.generation, camera.layout, interactions) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            gestureStart()
            var frame = latestCamera
            var transforming = false
            var held = false
            var remaining = viewConfiguration.longPressTimeoutMillis
            while (true) {
                val event = if (transforming || held) awaitPointerEvent() else withTimeoutOrNull(remaining) { awaitPointerEvent() }
                if (event == null) {
                    held = true
                    longPress()
                    continue
                }
                if (event.changes.any { it.isConsumed }) break
                val primary = event.changes.first()
                if (event.changes.none { it.pressed }) {
                    if (!held && !transforming && (primary.position - down.position).getDistance() <= viewConfiguration.touchSlop) {
                        primary.consume()
                        tap(primary.position)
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
                val next = mirGestureViewport(frame, interactions, previous, current, event.calculateZoom())
                if (next != frame.viewport) {
                    frame = frame.withViewport(next)
                    viewportChanged(next)
                }
                event.changes.forEach { it.consume() }
            }
        }
    }
    MirMarkers(camera, overlays.markers, sizes, markerContent, modifier.fillMaxSize().clipToBounds().then(gestures))
}

@Composable
private fun MirMarkers(
    camera: MapCameraSnapshot, markers: List<MapMarker>, sizes: MutableMap<String, IntSize>,
    content: @Composable (MapMarker) -> Unit, modifier: Modifier,
) {
    val composeMarkers = markers.filterNot { it.gpu }
    Layout(content = {
        for (marker in composeMarkers) key(marker.id) { Box { content(marker) } }
    }, modifier = modifier) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = children.map { it.measure(loose) }
        val width = camera.layout.width.coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = camera.layout.height.coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            sizes.clear()
            placeables.forEachIndexed { index, placeable ->
                val marker = composeMarkers[index]
                val size = IntSize(placeable.width, placeable.height)
                sizes[marker.id] = size
                val bounds = mirMarkerBounds(camera, marker, size)
                if (bounds.right > 0 && bounds.bottom > 0 && bounds.left < width && bounds.top < height) {
                    placeable.place(bounds.left.roundToInt(), bounds.top.roundToInt(), zIndex = marker.zIndex)
                }
            }
        }
    }
}
