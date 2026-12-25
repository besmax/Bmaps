/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.datastore.UserPreferencesRepository
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.camera.CameraMoveResult
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.MapController
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationValidation
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.jetbrains.compose.resources.StringResource

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class AnnotationEditorViewModel(
    repository: AnnotationRepository,
    private val preferences: UserPreferencesRepository,
    elevations: AnnotationElevationResolver,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AnnotationEditorState())
    internal val state = mutableState.asStateFlow()
    private val channel = Channel<StringResource>(Channel.BUFFERED)
    val events = channel.receiveAsFlow()
    private val queries = AnnotationQueries(viewModelScope, repository, mutableState, ::cancelExpansion)
    private val operations = AnnotationOperations(viewModelScope, repository, elevations, mutableState, channel, queries, ::onSaved)
    private val overlays = AnnotationOverlaySession(viewModelScope, mutableState)
    private val drafts = AnnotationDraftEditor(mutableState, channel, operations, ::cancelExpansion)

    init {
        viewModelScope.launch {
            preferences.preferences.retryWhen { _, _ -> delay(1000); true }.collect { saved ->
                drafts.updateStyle(saved.markerColor, saved.markerIcon)
                if (saved.clusterMapObjects != state.value.clusteringEnabled) cancelExpansion()
                mutableState.update { it.copy(clusteringEnabled = saved.clusterMapObjects, clusterMembers = emptyList()) }
            }
        }
        viewModelScope.launch { overlays.observe() }
    }

    fun open(id: PackageId) {
        if (id == queries.packageId) return
        overlays.reset()
        operations.detach()
        mutableState.value = AnnotationEditorState(clusteringEnabled = state.value.clusteringEnabled,
            overlayRevision = state.value.overlayRevision + 1)
        queries.open(id)
    }

    fun mapEvent(pyramid: TilePyramid, event: MapEvent) {
        if (!overlays.accept(pyramid)) return
        when (event) {
            is MapEvent.Tap -> {
                if (overlays.awaitingRenderer || state.value.centerMode) return
                val movingId = state.value.activeObject?.id?.takeIf { state.value.objectUi(it)?.moving == true }
                if (movingId != null) moveObjectTo(movingId, event.position)
                else pyramid.coordinateAt(event.position)?.let(::addPoint)
            }
            is MapEvent.ViewportChanged -> {
                val window = overlays.window(event) ?: return
                queries.updateBounds(pyramid, window)
            }
            else -> Unit
        }
    }

    fun panel(show: Boolean) {
        if (!state.value.busy) mutableState.update { it.copy(panel = show, undoMarkerId = null) }
    }

    fun retry() = queries.reload()
    fun visibility(kind: AnnotationKind, visible: Boolean) {
        cancelExpansion()
        mutableState.update {
            it.copy(
                layers = AnnotationLayer.forKind(kind).visibility(it.layers, visible),
                clusterMembers = emptyList())
        }
    }

    fun select(id: String, position: MapPoint? = null) {
        if (state.value.busy) return
        if (state.value.draft != null) {
            if (!state.value.centerMode && position != null) overlays.mapPyramid?.coordinateAt(position)?.let(::addPoint)
            return
        }
        cancelExpansion()
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        val manager = AnnotationLayer.forKind(value.kind)
        if (state.value.layers.none { it.kind == value.kind && it.visible }) return
        val coordinate = if (position == null || value.kind == AnnotationKind.MARKER) {
            value.coordinates.firstOrNull() ?: return
        } else overlays.mapPyramid?.coordinateAt(position) ?: return
        mutableState.update {
            it.copy(
                clusterMembers = emptyList(),
                layers = manager.openCallout(it.layers, id, coordinate),
                panel = false,
                error = null,
            )
        }
    }

    fun dismissSelection() {
        mutableState.update {
            it.copy(
                clusterMembers = emptyList(),
                layers = it.layers.clearInteractions())
        }
    }

    fun chooseObject(point: GeographicCoordinate? = null) {
        if (state.value.busy || state.value.draft != null) return
        dismissSelection()
        mutableState.update { it.copy(choosing = true, undoMarkerId = null, pressedPoint = point, panel = false, clusterMembers = emptyList()) }
    }

    fun closeChooser() {
        mutableState.update { it.copy(choosing = false, pressedPoint = null) }
    }

    fun create(kind: AnnotationKind) = drafts.create(kind)
    fun centerMode(enabled: Boolean) = drafts.centerMode(enabled)
    fun manualPoint(point: GeographicCoordinate?) = drafts.manualPoint(point)
    fun markerProperties(point: GeographicCoordinate) = drafts.markerProperties(point)
    fun quickMarker(point: GeographicCoordinate) = drafts.quickMarker(point)
    fun placeMarker(point: GeographicCoordinate) = drafts.placeMarker(point)
    fun repeatMarker(id: String) = drafts.repeatMarker(id)
    fun undoMarker(id: String) = drafts.undoMarker(id)
    fun expireUndo(id: String) = drafts.expireUndo(id)
    fun start(kind: AnnotationKind) = drafts.start(kind)
    fun edit(id: String? = state.value.activeObjectId) = drafts.edit(id)
    fun addPoint(point: GeographicCoordinate) = drafts.addPoint(point)
    fun name(value: String) = drafts.name(value)
    fun description(value: String) = drafts.description(value)
    fun color(value: String) = drafts.color(value)
    fun icon(value: String) = drafts.icon(value)
    fun undo() = drafts.undo()
    fun redo() = drafts.redo()
    fun requestDiscard(show: Boolean = true) = drafts.requestDiscard(show)
    fun removeVertex(index: Int) = drafts.removeVertex(index)
    fun replaceVertex(index: Int) = drafts.replaceVertex(index)
    fun properties(show: Boolean) = drafts.properties(show)
    fun cancel() = drafts.cancel()
    fun save() = drafts.save()

    fun moveObject(id: String) {
        if (state.value.busy || state.value.objectUi(id) == null) return
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        if (value.kind != AnnotationKind.MARKER) return
        mutableState.update { it.copy(layers = AnnotationLayer.MarkersLayer.moving(it.layers, id, true), error = null) }
    }

    fun confirmDelete(id: String, show: Boolean) {
        if (state.value.busy || state.value.objectUi(id) == null) return
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        mutableState.update { it.copy(layers = AnnotationLayer.forKind(value.kind).confirmDelete(it.layers, id, show)) }
    }

    fun delete(id: String) {
        if (state.value.objectUi(id)?.deleteConfirmation != true) return
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        operations.delete(value.id)
    }

    fun geoJson(show: Boolean) = operations.exchange.geoJson(show)

    fun geoJsonText(value: String) = operations.exchange.geoJsonText(value)

    fun importAnnotations() = operations.importAnnotations()

    fun exportGeoJson() = operations.exportGeoJson()

    internal fun cameraChanged(
        pyramid: TilePyramid?,
        camera: MapCameraSnapshot?,
        density: Float,
        switchingRenderer: Boolean = false,
    ) = overlays.cameraChanged(pyramid, camera, density, switchingRenderer, queries)

    internal fun clickOverlay(target: AnnotationHit, position: MapPoint, controller: MapController) {
        val editor = state.value
        if (overlays.awaitingRenderer || editor.busy || editor.propertiesOpen || target.revision != editor.overlayRevision) return
        when (target) {
            is AnnotationHit.Object -> select(target.id, position)
            is AnnotationHit.Vertex -> replaceVertex(target.index)
            is AnnotationHit.Cluster -> overlays.clusters.expand(target, position, controller)
        }
    }

    internal fun cameraResult(result: CameraMoveResult) = overlays.clusters.cameraResult(result)

    internal fun cancelExpansion() = overlays.clusters.cancel()

    private fun moveObjectTo(id: String, point: MapPoint) {
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        if (state.value.busy || state.value.objectUi(id)?.moving != true || value.kind != AnnotationKind.MARKER) return
        val pyramid = overlays.mapPyramid ?: return
        val destination = pyramid.coordinateAt(point) ?: return
        val moved = value.copy(coordinates = listOf(destination), elevations = emptyList())
        if (AnnotationValidation.error(moved) != null) {
            mutableState.update { it.copy(layers = AnnotationLayer.MarkersLayer.moving(it.layers, id, false), error = Res.string.annotations_invalid) }
            return
        }
        mutableState.update { it.copy(layers = AnnotationLayer.MarkersLayer.moving(it.layers, id, false)) }
        operations.save(moved)
    }

    private fun onSaved(savedMarker: Annotation?) {
        if (savedMarker != null) rememberStyle(savedMarker)
        mutableState.update {
            it.withoutDraft().copy(
                undoMarkerId = savedMarker?.id?.takeIf { _ -> it.newMarker },
                clusterMembers = emptyList(),
                geoJsonOpen = false,
                geoJson = "",
                layers = it.layers.clearInteractions()
            )
        }
    }

    private fun rememberStyle(marker: Annotation) {
        if (!drafts.updateStyle(marker.color, marker.icon)) return
        viewModelScope.launch {
            try {
                preferences.setMarkerStyle(marker.color, marker.icon)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A preference write must not turn a committed marker into a failed save.
            }
        }
    }
}
