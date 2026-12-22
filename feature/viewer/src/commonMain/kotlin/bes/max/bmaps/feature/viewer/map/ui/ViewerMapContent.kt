/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.feature.viewer.annotations.presentation.CalloutLocationViewModel
import bes.max.bmaps.feature.viewer.annotations.presentation.MapRouteSelection
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import dev.zacsweers.metrox.viewmodel.metroViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorState
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorViewModel
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationHit
import bes.max.bmaps.feature.viewer.annotations.presentation.annotationOverlays
import bes.max.bmaps.feature.viewer.annotations.presentation.renderData
import bes.max.bmaps.feature.viewer.annotations.ui.AnnotationClusterBadge
import bes.max.bmaps.feature.viewer.annotations.ui.MapObjectCallout
import bes.max.bmaps.feature.viewer.annotations.ui.icons.MarkerIcon
import bes.max.bmaps.feature.viewer.annotations.ui.icons.MovingMarkerIcon
import bes.max.bmaps.feature.viewer.map.presentation.ViewerState
import bes.max.bmaps.feature.viewer.map.presentation.ViewerViewModel
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.*
import bes.max.bmaps.core.mapengine.overlay.CurrentLocationOverlays
import bes.max.bmaps.core.mapengine.overlay.CURRENT_LOCATION_MARKER
import bes.max.bmaps.core.mapengine.overlay.CurrentLocationMarker
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.toMarkerBitmap
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.coordinateAt
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.integration.MapView
import bes.max.bmaps.core.mapengine.positionOf
import bes.max.bmaps.core.mapengine.GeographicCoordinate

@Composable
internal fun ViewerMapContent(
    model: ViewerViewModel,
    owner: MapRenderer,
    state: ViewerState,
    annotations: AnnotationEditorViewModel,
    annotationState: AnnotationEditorState,
    camera: MapCameraSnapshot?,
    calloutAnimated: Boolean,
    autoDismiss: Boolean,
    location: CurrentLocationOverlays = CurrentLocationOverlays(),
    onLocationGesture: () -> Unit = {},
    activityPaths: List<MapPath> = emptyList(),
    activityMarkers: List<MapMarker> = emptyList(),
    onActivityClick: ((String, MapPoint) -> Unit)? = null,
    onObjectRouteClick: (String, MapPoint) -> Unit = { _, _ -> },
    navigatorMarker: Boolean = false,
    markerCourse: Float? = null,
    onMapPan: () -> Unit = {},
    onStartPick: ((MapPoint) -> Unit)? = null,
    startBearing: Float? = null,
    onFollow: ((String) -> Unit)? = null,
    showCallout: Boolean = true,
    followLength: String? = null,
    routeSelection: MapRouteSelection? = null,
    routeBusy: Boolean = false,
    onRouteFollow: ((String) -> Unit)? = null,
    rotationEnabled: Boolean = false,
    tiltEnabled: Boolean = false,
    onRouteEdit: () -> Unit = {},
    onRouteDelete: () -> Unit = {},
) {
    val markerGrowth = remember { Animatable(1f) }
    val placementVersion = annotationState.markerPlacementVersion
    var lastPlacementVersion by remember { mutableLongStateOf(placementVersion) }
    LaunchedEffect(placementVersion) {
        if (placementVersion != lastPlacementVersion) {
            markerGrowth.snapTo(0f)
            lastPlacementVersion = placementVersion
            markerGrowth.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        }
    }
    val renderData = annotationState.renderData()
    val overlays = annotationState.presentation?.takeIf {
        it.data == renderData && it.display.pyramid == state.annotationPyramid &&
            it.display.camera?.session == camera?.session && it.display.camera?.generation == camera?.generation
    }?.overlays ?: remember(renderData, state.annotationPyramid) {
        annotationOverlays(annotationState, state.annotationPyramid)
    }
    fun currentMap() = owner === model.renderer && camera?.generation == model.generation
    val handleOverlayClick: (String, MapPoint) -> Unit = click@{ id, point ->
        if (!currentMap()) return@click
        if (onStartPick != null) onStartPick(point)
        else if (!state.immersive) {
            if (annotationState.centerMode && overlays.targets[id] !is AnnotationHit.Vertex) return@click
            if (id.startsWith("track:object-route:")) onObjectRouteClick(id.removePrefix("track:object-route:").substringBefore('~'), point)
            if (id.startsWith("track:recorded:")) onActivityClick?.invoke(id, point)
            overlays.targets[id]?.let { annotations.clickOverlay(it, point, owner.controller) }
        }
    }
    val annotationMarkers = remember(overlays.markers, overlays.targets, state.immersive, annotationState.draft?.kind) {
        overlays.markers.filterNot {
            overlays.targets[it.id] is AnnotationHit.Vertex &&
                (state.immersive || annotationState.draft?.kind == AnnotationKind.MARKER)
        }
    }
    val otherMarkers = remember(location.markers, activityMarkers) { location.markers + activityMarkers }
    val paths = remember(overlays.paths, location.paths, activityPaths) { overlays.paths + location.paths + activityPaths }
    val nativeMarkers = useViewerNativeMarkers(viewerAssistiveNavigation())
    val openCluster = remember(annotationState.clusterMembers) { annotationState.openClusterId() }
    val photos = remember(model, state.manifest?.id) { ViewerPhotoSession() }
    LaunchedEffect(photos, annotationState.catalogReady, annotationState.catalog) {
        photos.reconcile(annotationState)
    }
    val photoSession = photos.takeIf {
        nativeMarkers && state.manifest != null && !navigatorMarker && showCallout && !state.vectorOnly
    }
    val pins = viewerNativeMarkers(nativeMarkers, annotationMarkers, overlays.targets, annotationState, paths, otherMarkers,
        openCluster, photoSession?.previews.orEmpty())
    MapView(
        owner,
        Modifier.fillMaxSize()
            .then(viewerImmersiveGesture(state.immersive, model::toggleImmersive, tiltEnabled)),
        remember(pins, otherMarkers) { pins + otherMarkers },
        paths,
        handleOverlayClick,
        onGestureStart = gesture@{
            if (!currentMap()) return@gesture
            onLocationGesture()
            model.cancelLocationMove()
            annotations.cancelExpansion()
            if (autoDismiss && !annotationState.hasMovingObject) annotations.dismissSelection()
        },
        onPan = {
            if (currentMap()) {
                annotations.manualPoint(null)
                onMapPan()
            }
        },
        rotationEnabled = rotationEnabled,
        tiltEnabled = tiltEnabled,
        onLongPress = { point ->
            if (currentMap() && onStartPick == null && !navigatorMarker && !state.immersive && (state.manifest != null || state.vectorOnly) && state.error == null && !annotationState.busy && annotationState.draft == null) {
                if (state.vectorOnly) annotations.panel(true)
                else state.annotationPyramid?.coordinateAt(point)?.let(annotations::chooseObject)
            }
        }
    ) { marker ->
        if (marker.id == CURRENT_LOCATION_MARKER) CurrentLocationMarker(marker.label, navigatorMarker, markerCourse)
        else if (marker.id == "track:start") Box(
            Modifier.size(44.dp).border(2.dp, Color(0xFFFFB300), CircleShape), contentAlignment = Alignment.Center,
        ) { CurrentLocationMarker(marker.label, navigator = true, courseDegrees = startBearing) }
        else ViewerMarker(
            marker, overlays.targets[marker.id], annotationState, showSelection = !state.immersive,
            clusterSelected = marker.id == openCluster,
            photo = photoSession?.livePhoto(overlays.targets[marker.id], annotationState),
            placementProgress = { if (lastPlacementVersion == placementVersion) markerGrowth.value else 0f },
        ) {
            handleOverlayClick(marker.id, marker.position)
        }
    }
    if (!state.immersive && showCallout) {
        ViewerObjectCallout(model, owner, state, annotations, annotationState, camera, calloutAnimated, onFollow, followLength,
            routeSelection, routeBusy, onRouteFollow, onRouteEdit, onRouteDelete, photoSession)
    }
}

@Composable
private fun ViewerMarker(
    marker: MapMarker,
    target: AnnotationHit?,
    annotationState: AnnotationEditorState,
    showSelection: Boolean,
    clusterSelected: Boolean,
    photo: MapMarkerImage?,
    placementProgress: () -> Float,
    onClick: () -> Unit,
) {
    val cluster = target as? AnnotationHit.Cluster
    if (cluster != null) {
        if (clusterSelected && showSelection) {
            Box(Modifier.semantics(mergeDescendants = true) { selected = true }) {
                AnnotationClusterBadge(cluster.ids.size, onClick = onClick)
            }
        } else AnnotationClusterBadge(cluster.ids.size, onClick = onClick)
    } else {
        val label = marker.label.ifBlank { stringResource(Res.string.annotations_place) }
        val objectId = (target as? AnnotationHit.Object)?.id
        val objectUi = objectId?.let { annotationState.objectUi(it) }
        val moving = objectUi?.moving == true
        val isSelected = showSelection && objectUi?.calloutOpen == true
        val moveHint = stringResource(Res.string.annotations_move_hint)
        val size = when {
            photo != null -> Modifier.size(if (isSelected) 68.dp else 52.dp)
            objectId != null -> Modifier.size(48.dp, 72.dp)
            else -> Modifier.size(48.dp)
        }
        Box(size.clearAndSetSemantics {
            role = Role.Button
            contentDescription = label
            selected = isSelected
            if (moving) stateDescription = moveHint
            onClick { onClick(); true }
        }, contentAlignment = Alignment.BottomCenter) {
            if (photo != null) {
                androidx.compose.foundation.Image(remember(photo) { photo.toMarkerBitmap() }, null, Modifier.fillMaxSize())
            } else if (objectId != null) {
                MovingMarkerIcon(
                    marker.icon, marker.color, moving, isSelected, Modifier.fillMaxSize(),
                    appearanceProgress = {
                        if (annotationState.draft?.kind == AnnotationKind.MARKER && annotationState.draft.id == objectId)
                            placementProgress() else 1f
                    },
                )
            } else {
                MarkerIcon(marker.icon, marker.color, label, Modifier.size(36.dp))
            }
        }
    }
}

@Composable
private fun ViewerObjectCallout(
    model: ViewerViewModel,
    owner: MapRenderer,
    state: ViewerState,
    annotations: AnnotationEditorViewModel,
    annotationState: AnnotationEditorState,
    camera: MapCameraSnapshot?,
    animated: Boolean,
    onFollow: ((String) -> Unit)?,
    followLength: String?,
    routeSelection: MapRouteSelection?,
    routeBusy: Boolean,
    onRouteFollow: ((String) -> Unit)?,
    onRouteEdit: () -> Unit,
    onRouteDelete: () -> Unit,
    photos: ViewerPhotoSession?,
) {
    val activeObject = annotationState.activeObject
    val activeObjectUi = annotationState.activeObjectUi
    val locationModel = metroViewModel<CalloutLocationViewModel>()
    val locationState by locationModel.state.collectAsStateWithLifecycle()
    val coordinate = if (annotationState.pressedPoint != null) annotationState.pressedPoint
    else if (routeSelection != null) GeographicCoordinate(routeSelection.coordinate.latitude, routeSelection.coordinate.longitude)
    else if (activeObject?.kind == AnnotationKind.MARKER)
        activeObject.coordinates.firstOrNull() else activeObjectUi?.calloutCoordinate
    val manifest = state.manifest
    val storedElevation = if (annotationState.pressedPoint != null) null
    else if (routeSelection != null) routeSelection.elevationMeters else activeObject?.let { value ->
        val index = if (value.kind == AnnotationKind.MARKER) 0 else coordinate?.let(value.coordinates::indexOf) ?: -1
        value.elevations.getOrNull(index)?.meters
    }
    LaunchedEffect(locationModel, manifest?.id, coordinate, manifest?.elevation, storedElevation) {
        locationModel.select(manifest?.id, coordinate, manifest?.elevation != null && storedElevation == null)
    }
    DisposableEffect(locationModel) {
        onDispose { locationModel.select(null, null, false) }
    }
    val locationMatches = locationState.packageId == manifest?.id && locationState.coordinate == coordinate
    val photoMarker = activeObject?.takeIf {
        photos != null && routeSelection == null && it.kind == AnnotationKind.MARKER &&
            annotationState.draft == null && activeObjectUi?.deleteConfirmation != true
    }
    // Keep the picker registered when surface recreation temporarily hides the callout.
    val actions = if (photos == null || photoMarker == null) null else {
        key(photos, photoMarker.id) {
            rememberViewerPhotoActions(photos, photoMarker.id) {
                model.state.value.manifest?.id == manifest?.id &&
                    annotations.state.value.acceptsPhoto(photoMarker.id)
            }
        }
    }
    MapObjectCallout(
        renderer = owner,
        markerActions = actions,
        display = routeSelection?.display ?: annotationState.calloutDisplay,
        position = coordinate?.let { state.annotationPyramid?.positionOf(it) },
        camera = camera,
        displayCoordinate = locationState.displayCoordinate.takeIf { locationMatches },
        coordinateError = locationState.coordinateError.takeIf { locationMatches },
        coordinatesLoading = coordinate != null && (!locationMatches ||
            (locationState.displayCoordinate == null && locationState.coordinateError == null)),
        coordinateFormat = locationState.format,
        elevationMeters = storedElevation ?: locationState.elevationMeters.takeIf {
            locationMatches
        },
        animated = animated,
        busy = if (routeSelection != null) routeBusy else annotationState.busy,
        moving = routeSelection == null && activeObjectUi?.moving == true,
        error = annotationState.error.takeIf { routeSelection == null },
        routeLength = routeSelection?.length ?: followLength,
        onFollow = if (routeSelection != null) onRouteFollow?.let { callback -> { callback(routeSelection.id) } }
        else onFollow?.takeIf { activeObject?.kind == AnnotationKind.LINE }?.let { callback ->
            { activeObject?.id?.let(callback) }
        },
        onEdit = { if (routeSelection != null) onRouteEdit() else activeObject?.let { annotations.edit(it.id) } },
        onMove = { activeObject?.let { annotations.moveObject(it.id) } },
        onDelete = { if (routeSelection != null) onRouteDelete() else activeObject?.let { annotations.confirmDelete(it.id, true) } },
    )
}
