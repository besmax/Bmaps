/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import ovh.plrapps.mapcompose.api.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ovh.plrapps.mapcompose.ui.MapUI
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
fun RasterMap(
    renderer: RasterMapRenderer,
    modifier: Modifier = Modifier,
    markers: List<MapMarker> = emptyList(),
    paths: List<MapPath> = emptyList(),
    onOverlayClick: (String, MapPoint) -> Unit = { _, _ -> },
    onGestureStart: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onPan: () -> Unit = {},
    markerContent: @Composable (MapMarker) -> Unit = {},
) {
    RasterMapContent(renderer, modifier, markers, null, MapMarkerMode.Hybrid, {}, paths,
        onOverlayClick, onGestureStart, onLongPress, onPan, markerContent)
}

@Composable
fun RasterMap(
    renderer: RasterMapRenderer,
    markerLayer: MapMarkerLayer,
    modifier: Modifier = Modifier,
    markerMode: MapMarkerMode = MapMarkerMode.Hybrid,
    onMarkerStats: (MapMarkerStats) -> Unit = {},
    paths: List<MapPath> = emptyList(),
    onOverlayClick: (String, MapPoint) -> Unit = { _, _ -> },
    onGestureStart: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onPan: () -> Unit = {},
    markerContent: @Composable (MapMarker) -> Unit = {},
) {
    RasterMapContent(renderer, modifier, emptyList(), markerLayer, markerMode, onMarkerStats, paths,
        onOverlayClick, onGestureStart, onLongPress, onPan, markerContent)
}

@Composable
private fun RasterMapContent(
    renderer: RasterMapRenderer,
    modifier: Modifier,
    listMarkers: List<MapMarker>,
    markerLayer: MapMarkerLayer?,
    markerMode: MapMarkerMode,
    onMarkerStats: (MapMarkerStats) -> Unit,
    paths: List<MapPath>,
    onOverlayClick: (String, MapPoint) -> Unit,
    onGestureStart: () -> Unit,
    onLongPress: () -> Unit,
    onPan: () -> Unit,
    markerContent: @Composable (MapMarker) -> Unit,
) {
    val state by renderer.state.collectAsStateWithLifecycle()
    val capture by renderer.presentationCapture.collectAsStateWithLifecycle()
    if (renderer.usesMir) {
        val frameClock = rememberCoroutineScope().coroutineContext[MonotonicFrameClock]
        DisposableEffect(renderer, frameClock) {
            val unbind = frameClock?.let(renderer::bindFrameClock)
            onDispose { unbind?.invoke() }
        }
        val generation by renderer.mirContentGeneration.collectAsStateWithLifecycle(initialValue = null)
        val scene = state.mir?.takeIf { it.camera.generation == generation }
        val selection = markerLayer?.selection(scene?.camera, markerMode, mir = true)
        val markers = selection?.markers ?: listMarkers
        val background = MaterialTheme.colorScheme.background
        val geometry = remember(renderer, generation) { MirGeometryCache() }
        val overlays = scene?.let {
            remember(it.frame, it.camera, paths, markers, background) {
                geometry.render(it.frame.rotateRaster(it.camera).withBackground(background), it.camera, paths, markers)
            }
        }
        selection?.ReportStats(overlays?.markers.orEmpty(), onMarkerStats)
        Box(modifier.then(presentationDrawEstimate(capture.takeIf { scene != null })).onSizeChanged(renderer::resize)) {
            if (generation != null) key(renderer, generation) {
                MirGraphicsSurface(
                    scene?.camera?.session, overlays?.frame, capture, Modifier.fillMaxSize(), scene?.unavailable ?: {},
                )
                if (scene != null && overlays != null) {
                    MirInteraction(
                        scene.camera, scene.interactions, overlays, onOverlayClick, renderer.controller,
                        { renderer.controller.cancelMove(); onGestureStart() }, onLongPress, onPan,
                        scene.move, scene.tap, markerContent, Modifier.fillMaxSize(),
                    )
                }
            }
        }
        return
    }
    val selection = markerLayer?.let {
        val camera by renderer.camera.collectAsStateWithLifecycle()
        it.selection(camera.takeIf { state.engine != null }, markerMode, mir = false)
    }
    val markers = selection?.markers ?: listMarkers
    selection?.ReportStats(markers, onMarkerStats)
    val clicked by rememberUpdatedState(onOverlayClick)
    val marker by rememberUpdatedState(markerContent)
    val markerItems by rememberUpdatedState(markers.associateBy(MapMarker::id))
    val gesture by rememberUpdatedState(onGestureStart)
    val longPress by rememberUpdatedState(onLongPress)
    val pan by rememberUpdatedState(onPan)
    val engine = state.engine
    val scope = rememberCoroutineScope()
    var mapOrigin by remember { mutableStateOf(Offset.Zero) }
    val markerRegistry = remember(engine) {
        OverlayRegistry<MapMarker>(MapMarker::id, { item ->
                engine?.addMarker(
                    item.id, item.position.x, item.position.y,
                    relativeOffset = if (item.anchor == MapMarkerAnchor.CENTER) Offset(-0.5f, -0.5f) else Offset(-0.5f, -1f),
                    zIndex = item.zIndex,
                ) { markerItems[item.id]?.let { marker(it) } }
        }, { engine?.removeMarker(it) }, { previous, item ->
            if (previous.position != item.position) engine?.moveMarker(item.id, item.position.x, item.position.y)
            if (previous.zIndex != item.zIndex) engine?.updateMarkerZ(item.id, item.zIndex)
            if (previous.anchor != item.anchor) scope.launch(start = CoroutineStart.UNDISPATCHED) {
                engine?.updateMarkerOffset(
                    item.id,
                    relativeOffset = if (item.anchor == MapMarkerAnchor.CENTER) Offset(-0.5f, -0.5f) else Offset(-0.5f, -1f),
                    animationSpec = null,
                )
            }
        })
    }
    val pathRegistry = remember(engine) {
        OverlayRegistry<MapPath>(MapPath::id, { item ->
                engine?.addPath(item.id, color = item.color, width = 3.dp, zIndex = item.zIndex,
                    fillColor = if (item.filled) item.color.copy(alpha = 0.22f) else null,
                    clickable = item.clickable, simplify = 0f) {
                    item.points.forEach { addPoint(it.x, it.y) }
                }
        }, { engine?.removePath(it) })
    }
    SideEffect { markerRegistry.sync(markers); pathRegistry.sync(paths) }
    DisposableEffect(engine) {
        if (engine != null) {
            engine.onMarkerClick { id, x, y -> clicked(id, MapPoint(x, y)) }
            engine.onPathClick { id, x, y -> clicked(id, MapPoint(x, y)) }
        }
        onDispose {
            markerRegistry.clear()
            pathRegistry.clear()
            engine?.onMarkerClick { _, _, _ -> }
            engine?.onPathClick { _, _, _ -> }
        }
    }
    Box(modifier.then(presentationDrawEstimate(capture.takeIf { engine != null }))
        .onSizeChanged(renderer::resize).onGloballyPositioned {
        mapOrigin = it.positionInRoot()
    }.pointerInput(renderer) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (renderer.calloutTouchBounds.values.any { it.contains(down.position + mapOrigin) }) {
                while (currentEvent.changes.any { it.pressed }) awaitPointerEvent(PointerEventPass.Initial)
                return@awaitEachGesture
            }
            renderer.controller.cancelMove()
            gesture()
            var panned = false
            fun movement(event: androidx.compose.ui.input.pointer.PointerEvent): Boolean {
                val change = event.changes.firstOrNull { it.id == down.id } ?: return false
                val delta = change.position - down.position
                val moved = event.changes.count { it.pressed } > 1 ||
                    delta.x * delta.x + delta.y * delta.y > viewConfiguration.touchSlop * viewConfiguration.touchSlop
                if (moved && !panned) { panned = true; pan() }
                return moved
            }
            val recognizedLongPress = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var cancelled = false
                while (!cancelled) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        cancelled = true
                    } else {
                        cancelled = movement(event)
                    }
                }
                !cancelled
            } ?: true
            if (recognizedLongPress) longPress()
            while (currentEvent.changes.any { it.pressed }) {
                movement(awaitPointerEvent(PointerEventPass.Initial))
            }
        }
    }) {
        state.engine?.let { MapUI(Modifier.fillMaxSize(), it) }
    }
}

@Composable
private fun presentationDrawEstimate(capture: MapPresentationCapture?): Modifier {
    if (capture == null) return Modifier
    DisposableEffect(capture) {
        onDispose { capture.breakComposeSeries() }
    }
    return remember(capture) {
        Modifier.drawWithContent {
            drawContent()
            capture.recordComposeDraw()
        }
    }
}

@Composable
private fun MapMarkerLayer.selection(camera: MapCameraSnapshot?, mode: MapMarkerMode, mir: Boolean) =
    remember(this, revision, camera, mode, mir) { query(camera, mode, mir) }

@Composable
private fun MarkerSelection.ReportStats(emitted: List<MapMarker>, report: (MapMarkerStats) -> Unit) {
    val counts = remember(this, emitted) { stats(emitted) }
    val latest by rememberUpdatedState(report)
    LaunchedEffect(counts) { latest(counts) }
}
