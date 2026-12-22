/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.integration

import bes.max.bmaps.core.mapengine.render.comparisonPane

import bes.max.bmaps.core.mapengine.*

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.render.rotateRaster
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.diagnostics.GraphicsPreview
import bes.max.bmaps.core.mapengine.graphics.PerspectiveEffect
import bes.max.bmaps.core.mapengine.metrics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.diagnostics.MirCanvasPreview
import bes.max.bmaps.core.mapengine.diagnostics.canvasReference
import bes.max.bmaps.core.mapengine.diagnostics.overlayCamera
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerLayer
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.core.mapengine.overlay.MapMarkerStats
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.overlay.MarkerSelection
import bes.max.bmaps.core.mapengine.render.MirGeometryCache
import bes.max.bmaps.core.mapengine.render.MirGraphicsSurface
import bes.max.bmaps.core.mapengine.render.MirOverlayFrame
import bes.max.bmaps.core.mapengine.render.insertVectors
import bes.max.bmaps.core.mapengine.render.mirInteractionModifier
import bes.max.bmaps.core.mapengine.render.mirMarkerBounds
import bes.max.bmaps.core.mapengine.render.withBackground
import bes.max.bmaps.core.mapengine.terrain.visibleParents
import bes.max.bmaps.core.mapengine.terrain.cityGeometry
import bes.max.bmaps.core.mapengine.tiles.deviceLoadProbe
import bes.max.bmaps.core.mapengine.vector.MapVectorTile
import bes.max.bmaps.core.mapengine.vector.PoiCandidates
import bes.max.bmaps.core.mapengine.vector.distributedPois
import bes.max.bmaps.core.mapengine.vector.highlightedFrame
import bes.max.bmaps.core.mapengine.vector.poiGrid
import bes.max.bmaps.core.mapengine.vector.poiLayerZoom
import bes.max.bmaps.core.mapengine.vector.preparePois
import bes.max.bmaps.core.mapengine.vector.projectVectors
import bes.max.bmaps.core.mapengine.vector.projectedVectorNames
import bes.max.bmaps.core.mapengine.vector.projectedVectorPois
import bes.max.bmaps.core.mapengine.render.insertSymbols
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Constraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onSizeChanged
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.mir.compose.MirSurfaceMap

@Composable
fun MapView(
    renderer: MapRenderer,
    modifier: Modifier = Modifier,
    markers: List<MapMarker> = emptyList(),
    paths: List<MapPath> = emptyList(),
    onOverlayClick: (String, MapPoint) -> Unit = { _, _ -> },
    onGestureStart: () -> Unit = {},
    onLongPress: (MapPoint) -> Unit = {},
    onPan: () -> Unit = {},
    rotationEnabled: Boolean? = null,
    tiltEnabled: Boolean = false,
    vectorTiles: List<MapVectorTile> = emptyList(),
    markerContent: @Composable (MapMarker) -> Unit = {},
) {
    MapViewContent(renderer, modifier, markers, null, MapMarkerMode.Hybrid, {}, paths,
        onOverlayClick, onGestureStart, onLongPress, onPan, false, rotationEnabled, tiltEnabled, vectorTiles, markerContent)
}

@Composable
fun MapView(
    renderer: MapRenderer,
    markerLayer: MapMarkerLayer,
    modifier: Modifier = Modifier,
    canvasPreview: Boolean = false,
    markerMode: MapMarkerMode = MapMarkerMode.Hybrid,
    onMarkerStats: (MapMarkerStats) -> Unit = {},
    paths: List<MapPath> = emptyList(),
    onOverlayClick: (String, MapPoint) -> Unit = { _, _ -> },
    onGestureStart: () -> Unit = {},
    onLongPress: (MapPoint) -> Unit = {},
    onPan: () -> Unit = {},
    rotationEnabled: Boolean? = null,
    vectorTiles: List<MapVectorTile> = emptyList(),
    markerContent: @Composable (MapMarker) -> Unit = {},
) {
    MapViewContent(renderer, modifier, emptyList(), markerLayer, markerMode, onMarkerStats, paths,
        onOverlayClick, onGestureStart, onLongPress, onPan, canvasPreview, rotationEnabled, false, vectorTiles, markerContent)
}

@Composable
private fun MapViewContent(
    renderer: MapRenderer,
    modifier: Modifier,
    listMarkers: List<MapMarker>,
    markerLayer: MapMarkerLayer?,
    markerMode: MapMarkerMode,
    onMarkerStats: (MapMarkerStats) -> Unit,
    paths: List<MapPath>,
    onOverlayClick: (String, MapPoint) -> Unit,
    onGestureStart: () -> Unit,
    onLongPress: (MapPoint) -> Unit,
    onPan: () -> Unit,
    canvasPreview: Boolean,
    rotationEnabled: Boolean?,
    tiltEnabled: Boolean,
    vectorTiles: List<MapVectorTile>,
    markerContent: @Composable (MapMarker) -> Unit,
) {
    val state by renderer.state.collectAsStateWithLifecycle()
    val capture by renderer.presentationCapture.collectAsStateWithLifecycle()
    val loadProbe = deviceLoadProbe()
    DisposableEffect(renderer, loadProbe) {
        onDispose(renderer.bindLoadProbe(loadProbe))
    }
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
    val hidden by renderer.hiddenVectorCategories.collectAsStateWithLifecycle()
    val activeHit by renderer.inspection.hit.collectAsStateWithLifecycle()
    val labPreview by renderer.preview.collectAsStateWithLifecycle()
    val labelCamera = scene?.camera?.overlayCamera(labPreview.takeUnless { canvasPreview })
    val terrain = (labPreview as? GraphicsPreview)?.terrainField.takeIf { labelCamera?.terrain != null }
    val names = scene?.let { projectedVectorNames(it.names, requireNotNull(labelCamera), options = it.options) }.orEmpty()
    val inspecting by renderer.inspection.active.collectAsStateWithLifecycle()
    val zoom = labelCamera?.poiLayerZoom()
    var candidates = 0
    val pois = if (!inspecting || scene == null || scene.inspected.isEmpty() || zoom == null) emptyList() else {
        val camera = requireNotNull(labelCamera)
        val grid = camera.poiGrid()
        val prepared = remember(scene.inspected, grid, hidden, zoom) {
            preparePois(grid) { add -> scene.inspected.forEach { tile -> tile.forEachPoi(hidden, zoom, add) } }
        }
        val ordered = prepared ?: remember(scene.inspected, camera, hidden) {
            val visible = PoiCandidates(grid)
            for (tile in scene.inspected) tile.forEachPoi(hidden, zoom) { poi ->
                val center = camera.screenPosition(poi.point)
                if (center.x >= 0 && center.x < camera.layout.width && center.y >= 0 && center.y < camera.layout.height)
                    visible.offer(poi)
            }
            distributedPois(visible.entries, camera)
        }
        candidates = ordered.size
        projectedVectorPois(ordered, camera, names)
    }
    DisposableEffect(renderer, tiltEnabled) {
        onDispose { renderer.viewerPitch.value = 0 }
    }
    val pitch = scene?.camera?.pitch ?: 0
    val preview = remember(labPreview, pitch) {
        if (pitch == 0 || labPreview != null) labPreview else PerspectiveEffect(pitch)
    }
    val faces = if (terrain != null && scene != null && (labPreview as? GraphicsPreview)?.city == true)
        cityGeometry(terrain, requireNotNull(labelCamera), remember(scene.inspected) {
            scene.inspected.visibleParents({ it.opacity }, { it.buildingSource() })
        }) else emptyList()
    val overlays = scene?.let {
        val raw = remember(it.frame, it.camera, background) {
            it.frame.copy(rasterEnd = it.frame.draws.size).rotateRaster(it.camera).withBackground(background)
        }
        val base = highlightedFrame(raw, activeHit)
        val vectors = remember(labelCamera, vectorTiles) { projectVectors(requireNotNull(labelCamera), vectorTiles) }
        remember(base, labelCamera, paths, markers, vectors, names, pois, preview, canvasPreview, faces) {
            val foreground = geometry.render(base, requireNotNull(labelCamera), paths, markers)
            val content = foreground.insertVectors(base.draws.size, vectors)
            val index = base.draws.size + (content.frame.draws.size - foreground.frame.draws.size)
            val result = content.insertSymbols(index, names, pois.map { it.draw })
            if (preview == null) result else MirOverlayFrame(
                if (canvasPreview) canvasReference(result.frame, labPreview) else result.frame.copy(),
                result.markers, result.paths,
            )
        }
    }
    if (inspecting) {
        val visibility = remember(overlays, scene, names, pois, candidates, zoom) {
            if (overlays == null) null else
                bes.max.bmaps.core.mapengine.vector.vectorVisibility(overlays.frame, names, pois, candidates,
                    scene.inspected.size, scene.evicted, zoom, pitch)
        }
        androidx.compose.runtime.SideEffect { renderer.inspection.visibility.value = visibility }
    }
    val submission = remember(preview, overlays) {
        if (!canvasPreview && preview is GraphicsPreview && overlays != null && scene != null)
            preview.bind(overlays.frame, scene.camera.visibleWindow, faces)
        else preview
    }
    selection?.ReportStats(overlays?.markers.orEmpty(), onMarkerStats)
    val paired by renderer.comparingMaps.collectAsStateWithLifecycle()
    if (paired) {
        Layout(modifier = modifier.onSizeChanged { renderer.resize(comparisonPane(it)) }, content = {
            MirGraphicsSurface(scene?.camera?.session, overlays?.frame, capture, Modifier, renderer.frames, renderer.inspection, null,
                scene?.unavailable ?: {})
            repeat(2) {
                val gestures = if (scene == null || overlays == null) Modifier else mirInteractionModifier(
                    scene.camera, scene.interactions.copy(rotation = rotationEnabled == true), overlays,
                    onOverlayClick, renderer.controller, onGestureStart, onLongPress, onPan,
                    { renderer.state.value.mir }, {}, emptyMap(), renderer.frames::wasSubmitted,
                )
                Box(gestures)
            }
        }) { children, constraints ->
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val pane = comparisonPane(IntSize(w, h))
            val surface = children[0].measure(Constraints.fixed(w, h))
            val bounds = Constraints.fixed(pane.width, pane.height)
            val first = children[1].measure(bounds)
            val second = children[2].measure(bounds)
            layout(w, h) {
                surface.place(0, 0)
                first.place(0, 0)
                second.place(w - pane.width, h - pane.height)
            }
        }
        return
    }
    val hostModifier = modifier.then(presentationDrawEstimate(capture.takeIf { scene != null }))
        .onSizeChanged(renderer::resize)
    key(renderer, generation) {
        MirSurfaceMap(
            modifier = hostModifier,
            markers = remember(overlays) { overlays?.composeMarkers().orEmpty() },
            markerKey = MapMarker::id,
            markerZIndex = MapMarker::zIndex,
            markerOffset = { marker, size -> mirMarkerBounds(checkNotNull(scene).camera, marker, size).topLeft },
            surface = { surfaceModifier ->
                if (generation != null) {
                    if (canvasPreview) MirCanvasPreview(overlays?.frame)
                    else MirGraphicsSurface(scene?.camera?.session, overlays?.frame, capture, surfaceModifier, renderer.frames, renderer.inspection, submission,
                        scene?.unavailable ?: {})
                }
            },
            overlayModifier = { sizes ->
                if (scene == null || overlays == null) Modifier
                else mirInteractionModifier(
                    scene.camera, rotationEnabled?.let { scene.interactions.copy(rotation = it) } ?: scene.interactions, overlays, onOverlayClick, renderer.controller,
                    onGestureStart, onLongPress, onPan,
                    { renderer.state.value.mir }, { point ->
                        if (renderer.state.value.mir === scene &&
                            !renderer.inspection.tap(scene, overlays.frame, point, pois)) scene.tap(point)
                    }, sizes, if (canvasPreview) ({ true }) else renderer.frames::wasSubmitted,
                    if (tiltEnabled) ({ renderer.viewerPitch.value = it }) else null,
                )
            },
            markerContent = markerContent,
        )
    }
}

internal fun MirOverlayFrame.composeMarkers(): List<MapMarker> = markers.filterNot { it.gpu }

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
