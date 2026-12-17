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
    val ratio = viewport.scale / scale
    val window = camera.visibleWindow
    fun center(origin: Double, span: Double, size: Int, from: Float, to: Float): Double {
        val half = size / 2.0
        return (origin + ((from - half) - (to - half) * ratio) * span / size).coerceIn(0.0, 1.0)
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
    gpuSize: IntSize = IntSize.Zero,
): MapMarker? = markers.asReversed().asSequence().filter { marker ->
    val size = if (marker.gpu) gpuSize else sizes[marker.id] ?: return@filter false
    mirMarkerBounds(camera, marker, size).contains(pixel)
}.maxByOrNull { it.zIndex }

internal fun mirHitPath(camera: MapCameraSnapshot, paths: List<MapPath>, pixel: Offset, tolerance: Float): MapPath? =
    paths.asReversed().asSequence().filter { it.clickable && hitsPath(camera, it, pixel, tolerance) }
        .maxByOrNull { it.zIndex }

private fun hitsPath(camera: MapCameraSnapshot, path: MapPath, pixel: Offset, tolerance: Float): Boolean {
    if (path.points.size < 2) return false
    var inside = false
    var start = mirScreenPosition(camera, if (path.filled) path.points.last() else path.points.first())
    val first = if (path.filled) 0 else 1
    for (index in first until path.points.size) {
        val end = mirScreenPosition(camera, path.points[index])
        val dx = end.x.toDouble() - start.x
        val dy = end.y.toDouble() - start.y
        val px = pixel.x.toDouble() - start.x
        val py = pixel.y.toDouble() - start.y
        val lengthSquared = dx * dx + dy * dy
        val t = if (lengthSquared > 0) ((px * dx + py * dy) / lengthSquared).coerceIn(0.0, 1.0) else 0.0
        val gapX = px - t * dx
        val gapY = py - t * dy
        if (gapX * gapX + gapY * gapY <= tolerance * tolerance) return true
        if (path.filled && (start.y > pixel.y) != (end.y > pixel.y) && px < dx * py / dy) inside = !inside
        start = end
    }
    return inside
}

@Composable
internal fun MirInteraction(
    camera: MapCameraSnapshot,
    interactions: MapInteractions,
    markers: List<MapMarker>,
    paths: List<MapPath>,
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
    val pathTolerance = with(density) { 8.dp.toPx() }
    val gpuDiameter = MIR_PIN_SIZE
    val tap by rememberUpdatedState<(Offset) -> Unit> { pixel ->
        val marker = mirHitMarker(camera, markers, sizes, pixel, IntSize(gpuDiameter, gpuDiameter))
        val point = mirTapPosition(camera, pixel)
        val path = if (point != null && (marker == null || marker.gpu)) mirHitPath(camera, paths, pixel, pathTolerance) else null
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
    MirMarkers(camera, markers, sizes, markerContent, modifier.fillMaxSize().clipToBounds().then(gestures))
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
