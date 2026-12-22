/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class, kotlinx.coroutines.FlowPreview::class)

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.camera.CameraMoveOutcome
import bes.max.bmaps.core.mapengine.camera.CameraMoveResult
import bes.max.bmaps.core.mapengine.camera.MapController

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.coverageWindow
import bes.max.bmaps.core.mapengine.tiles.worldWindow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.datastore.UserPreferencesRepository
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationGeoJson
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationImport
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationValidation
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.feature.viewer.annotations.ui.icons.MarkerIcons
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlin.uuid.Uuid
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.jetbrains.compose.resources.StringResource

internal data class AnnotationEditorState(
    val items: List<Annotation> = emptyList(),
    val catalog: List<Annotation> = emptyList(),
    val catalogReady: Boolean = false,
    val catalogTooMany: Boolean = false,
    val catalogFailed: Boolean = false,
    val clusteringEnabled: Boolean = true,
    val presentation: AnnotationPresentation? = null,
    val overlayRevision: Long = 0,
    val layers: List<AnnotationLayerState> = AnnotationKind.entries.map { AnnotationLayerState(it) },
    val panel: Boolean = false,
    val draft: Annotation? = null,
    val markerPlacementVersion: Long = 0,
    val history: List<Annotation> = emptyList(),
    val redoHistory: List<Annotation> = emptyList(),
    val centerMode: Boolean = false,
    val newMarker: Boolean = false,
    val undoMarkerId: String? = null,
    val choosing: Boolean = false,
    val pressedPoint: GeographicCoordinate? = null,
    val enteredPoint: GeographicCoordinate? = null,
    val discardRequested: Boolean = false,
    val propertiesOpen: Boolean = false,
    val clusterMembers: List<Annotation> = emptyList(),
    val replacingVertex: Int? = null,
    val busy: Boolean = false,
    val truncated: Boolean = false,
    val error: StringResource? = null,
    val geoJsonOpen: Boolean = false,
    val geoJson: String = "",
    val geoJsonExport: Boolean = false,
) {
    val source: List<Annotation> get() = if (catalogReady) catalog else items
    val objectItems = items.filter { it.kind != AnnotationKind.LINE }.map {
        MapAnnotationItem(it.id, it.name, it.kind)
    }.toImmutableList()
    val routeItems = source.filter { it.kind == AnnotationKind.LINE }.map {
        MapRouteItem(it.id, it.name, 1, it.coordinates.size)
    }.toImmutableList()
    val activeObjectId: String? get() = layers.firstNotNullOfOrNull { layer ->
        layer.objectStates.entries.firstOrNull { it.value.calloutOpen }?.key
    }
    val activeObject: Annotation? get() = activeObjectId?.let { id -> source.firstOrNull { it.id == id } }
    val calloutDisplay: MapObjectCalloutDisplay? get() = activeObject?.calloutDisplay()
    val activeObjectUi: AnnotationObjectUiState? get() = activeObjectId?.let(::objectUi)
    val hasMovingObject: Boolean get() = activeObject != null && activeObjectUi?.moving == true
    fun objectUi(id: String): AnnotationObjectUiState? = layers.firstNotNullOfOrNull { it.objectStates[id] }
}

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class AnnotationEditorViewModel(
    private val repository: AnnotationRepository,
    private val preferences: UserPreferencesRepository,
    private val elevations: AnnotationElevationResolver,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AnnotationEditorState())
    internal val state = mutableState.asStateFlow()
    private val channel = Channel<StringResource>(Channel.BUFFERED)
    val events = channel.receiveAsFlow()
    private val managers = listOf(MarkersLayer(), RouteLayer(), PolygonLayer())
    private var packageId: PackageId? = null
    private var bounds: BoundingBox? = null
    private var mapPyramid: TilePyramid? = null
    private var awaitingRenderer = false
    private var query: Job? = null
    private var catalogQuery: Job? = null
    private var mutation: Job? = null
    private var pendingImport: Pair<String, List<Annotation>>? = null
    private val display = MutableStateFlow(AnnotationDisplay())
    private var expansionJob: Job? = null
    private var expansion: ClusterExpansion? = null
    private var expansionController: MapController? = null
    private var requestId = 0L
    private var markerColor = "#E53935"
    private var markerIcon = "place"

    init {
        viewModelScope.launch {
            preferences.preferences.retryWhen { _, _ -> delay(1000); true }.collect { saved ->
                markerColor = saved.markerColor
                markerIcon = saved.markerIcon
                if (saved.clusterMapObjects != state.value.clusteringEnabled) cancelExpansion()
                mutableState.update { it.copy(clusteringEnabled = saved.clusterMapObjects, clusterMembers = emptyList()) }
            }
        }
        viewModelScope.launch {
            var preparedKey: Pair<AnnotationRenderData, TilePyramid>? = null
            var prepared: AnnotationClusterer? = null
            var groupKey: Triple<Double, Double, Float>? = null
            var groups = emptyList<AnnotationGroup>()
            combine(state.map { it.renderData() }.distinctUntilChanged(), display) { data, view -> data to view }
                .sample(50).collectLatest { (data, view) ->
                    val pyramid = view.pyramid ?: return@collectLatest
                    val camera = view.camera
                    val overlays = withContext(Dispatchers.Default) {
                        if (data.cluster && camera != null && camera.pyramid == pyramid) {
                            val key = data to pyramid
                            if (preparedKey != key) {
                                prepared = AnnotationClusterer(data.values, pyramid, data.visible, data.selectedId)
                                preparedKey = key
                                groupKey = null
                            }
                            val nextGroupKey = Triple(camera.viewport.scale, camera.fitScale, view.density)
                            if (groupKey != nextGroupKey) {
                                val context = currentCoroutineContext()
                                groups = prepared!!.groups(camera, view.density) { context.ensureActive() }
                                groupKey = nextGroupKey
                            }
                            prepared!!.render(groups, data.overlayRevision)
                        } else {
                            annotationOverlays(AnnotationEditorState(items = data.values,
                                layers = AnnotationKind.entries.map { AnnotationLayerState(it, it in data.visible) },
                                draft = data.draft, overlayRevision = data.overlayRevision), pyramid, data.selectedId)
                        }
                    }
                    if (state.value.renderData() == data && display.value.camera?.session == camera?.session &&
                        display.value.camera?.generation == camera?.generation && display.value.pyramid == pyramid) {
                        mutableState.update { it.copy(presentation = AnnotationPresentation(data, view, overlays)) }
                    }
                }
        }
    }

    internal fun cameraChanged(pyramid: TilePyramid?, camera: MapCameraSnapshot?, density: Float, switchingRenderer: Boolean = false) {
        val previous = display.value
        val current = camera?.takeIf { it.pyramid == pyramid }
        mapPyramid = pyramid
        awaitingRenderer = current == null && (switchingRenderer || awaitingRenderer)
        if (switchingRenderer || previous.pyramid != pyramid || previous.camera?.session != current?.session ||
            previous.camera?.generation != current?.generation) {
            cancelExpansion()
            mutableState.update { it.copy(overlayRevision = it.overlayRevision + 1, presentation = null,
                clusterMembers = if (switchingRenderer) it.clusterMembers else emptyList()) }
        }
        display.value = AnnotationDisplay(pyramid, current, density)
        if (current != null && (current.transformed || previous.camera?.transformed != false)) {
            updateBounds(current.pyramid, current.coverageWindow)
        }
    }

    internal fun clickOverlay(target: AnnotationHit, position: MapPoint, controller: MapController) {
        val editor = state.value
        if (awaitingRenderer || editor.busy || editor.propertiesOpen || target.revision != editor.overlayRevision) return
        when (target) {
            is AnnotationHit.Object -> select(target.id, position)
            is AnnotationHit.Vertex -> replaceVertex(target.index)
            is AnnotationHit.Cluster -> {
                if (expansion != null || state.value.draft != null || !state.value.clusteringEnabled) return
                val view = display.value
                val camera = view.camera ?: return
                val data = state.value.renderData()
                if (!data.cluster || !data.values.map { it.id }.containsAll(target.ids)) return
                val pending = ClusterExpansion(++requestId, target.ids, data, view)
                expansion = pending
                expansionController = controller
                expansionJob = viewModelScope.launch {
                    val destination = withContext(Dispatchers.Default) {
                        val context = currentCoroutineContext()
                        val clusterer = AnnotationClusterer(data.values, camera.pyramid, data.visible, data.selectedId)
                        clusterer.splittingScale(target.ids, camera, view.density) { context.ensureActive() }
                            ?.let { camera.viewport.copy(center = clusterer.focus(target.ids, position, camera), scale = it) }
                    }
                    if (expansion !== pending || state.value.renderData() != data || display.value != view) {
                        cancelExpansion(); return@launch
                    }
                    if (destination == null) {
                        expansion = null
                        showClusterMembers(target.ids)
                    } else controller.moveTo(camera.session, pending.requestId, destination)
                }
            }
        }
    }

    internal fun cameraResult(result: CameraMoveResult) {
        val pending = expansion?.takeIf { it.requestId == result.requestId && it.display.camera?.session == result.session } ?: return
        expansion = null
        if (result.outcome == CameraMoveOutcome.CANCELLED || state.value.renderData() != pending.data) return
        val camera = result.camera
        expansionJob = viewModelScope.launch {
            val stillGrouped = camera == null || withContext(Dispatchers.Default) {
                AnnotationClusterer(pending.data.values, camera.pyramid, pending.data.visible, pending.data.selectedId)
                    .groups(camera, pending.display.density).any { it.ids.containsAll(pending.ids) }
            }
            if (state.value.renderData() == pending.data && display.value.camera?.session == result.session && stillGrouped) showClusterMembers(pending.ids)
        }
    }

    private fun showClusterMembers(ids: List<String>) {
        mutableState.update { it.copy(clusterMembers = it.catalog.filter { item -> item.id in ids }.sortedBy { item -> item.id }) }
    }

    internal fun cancelExpansion() {
        expansionJob?.cancel()
        expansion = null
        expansionController?.cancelMove()
        expansionController = null
    }

    fun open(id: PackageId) {
        if (id == packageId) return
        cancelExpansion()
        display.value = AnnotationDisplay()
        query?.cancel(); catalogQuery?.cancel(); mutation?.cancel()
        packageId = id
        pendingImport = null
        bounds = null
        mapPyramid = null
        awaitingRenderer = false
        managers.forEach { it.visibility(true); it.clearInteractions() }
        mutableState.value = AnnotationEditorState(clusteringEnabled = state.value.clusteringEnabled,
            overlayRevision = state.value.overlayRevision + 1)
        refresh()
        loadCatalog()
    }

    fun mapEvent(pyramid: TilePyramid, event: MapEvent) {
        if (display.value.pyramid?.let { it != pyramid } == true) return
        mapPyramid = pyramid
        when (event) {
            is MapEvent.Tap -> {
                if (awaitingRenderer || state.value.centerMode) return
                val movingId = state.value.activeObject?.id?.takeIf { state.value.objectUi(it)?.moving == true }
                if (movingId != null) moveObjectTo(movingId, event.position)
                else pyramid.coordinateAt(event.position)?.let(::addPoint)
            }
            is MapEvent.ViewportChanged -> {
                val camera = display.value.camera
                val window = if (camera != null && camera.transformed) camera.coverageWindow
                    else event.visibleWindow ?: return
                updateBounds(pyramid, window)
            }
            else -> Unit
        }
    }

    private fun updateBounds(pyramid: TilePyramid, window: MapWindow) {
        val world = pyramid.worldWindow(window)
        val nw = WebMercator.geographic(MapPoint(world.left.coerceIn(0.0, 1.0), world.top.coerceIn(0.0, 1.0))) ?: return
        val se = WebMercator.geographic(MapPoint(world.right.coerceIn(0.0, 1.0), world.bottom.coerceIn(0.0, 1.0))) ?: return
        val next = BoundingBox(nw.longitude, se.latitude, se.longitude, nw.latitude)
        if (bounds == next) return
        bounds = next
        refresh(debounce = true)
    }

    private fun refresh(debounce: Boolean = false) {
        val id = packageId ?: return
        val box = bounds
        query?.cancel()
        query = viewModelScope.launch {
            if (debounce) delay(180)
            try {
                val items = mutableListOf<Annotation>()
                var cursor: String? = null
                do {
                    when (val result = repository.annotations(id, box, cursor)) {
                        is PackageResult.Failure -> {
                            mutableState.update { it.copy(error = Res.string.annotations_load_error) }; return@launch
                        }

                        is PackageResult.Success -> {
                            items += result.value.items; cursor = result.value.nextCursor
                        }
                    }
                } while (cursor != null && items.size < AnnotationGeoJson.MAX_FEATURES)
                if (!state.value.catalogReady) managers.forEach { it.retainObjects(items) }
                mutableState.update {
                    it.copy(
                        items = items,
                        layers = managers.map { layer -> layer.state },
                        truncated = cursor != null,
                        error = null
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(error = Res.string.annotations_load_error) }
            }
        }
    }

    private fun loadCatalog() {
        val id = packageId ?: return
        catalogQuery?.cancel()
        cancelExpansion()
        mutableState.update { it.copy(catalog = emptyList(), catalogReady = false, catalogFailed = false, catalogTooMany = false, clusterMembers = emptyList(), presentation = null) }
        catalogQuery = viewModelScope.launch {
            try {
                val values = mutableListOf<Annotation>()
                var cursor: String? = null
                val cursors = mutableSetOf<String>()
                do {
                    when (val result = repository.annotations(id, after = cursor)) {
                        is PackageResult.Failure -> {
                            mutableState.update { it.copy(catalog = emptyList(), catalogReady = false, catalogTooMany = false, catalogFailed = true) }
                            return@launch
                        }
                        is PackageResult.Success -> {
                            values += result.value.items
                            require(values.map { it.id }.distinct().size == values.size)
                            require(result.value.nextCursor == null || result.value.nextCursor != cursor)
                            if (values.size > MAX_CLUSTER_OBJECTS || (result.value.nextCursor != null && values.size == MAX_CLUSTER_OBJECTS)) {
                                mutableState.update { it.copy(catalog = emptyList(), catalogReady = false, catalogTooMany = true, catalogFailed = false) }
                                return@launch
                            }
                            cursor = result.value.nextCursor
                            require(cursor == null || cursors.add(cursor))
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    if (packageId != id) return@launch
                } while (cursor != null)
                managers.forEach { it.retainObjects(values) }
                mutableState.update { it.copy(catalog = values, catalogReady = true, catalogTooMany = false, catalogFailed = false,
                    layers = managers.map { layer -> layer.state }) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                mutableState.update { it.copy(catalog = emptyList(), catalogReady = false, catalogTooMany = false, catalogFailed = true) }
            }
        }
    }

    fun panel(show: Boolean) {
        if (!state.value.busy) mutableState.update { it.copy(panel = show, undoMarkerId = null) }
    }

    fun retry() { refresh(); loadCatalog() }
    fun visibility(kind: AnnotationKind, visible: Boolean) {
        cancelExpansion()
        managers.first { it.kind == kind }.visibility(visible)
        mutableState.update {
            it.copy(
                layers = managers.map { layer -> layer.state },
                clusterMembers = emptyList())
        }
    }

    fun select(id: String, position: MapPoint? = null) {
        if (state.value.busy) return
        if (state.value.draft != null) {
            if (!state.value.centerMode && position != null) mapPyramid?.coordinateAt(position)?.let(::addPoint)
            return
        }
        cancelExpansion()
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        val manager = managers.first { it.kind == value.kind }
        if (!manager.state.visible) return
        val coordinate = if (position == null || value.kind == AnnotationKind.MARKER) {
            value.coordinates.firstOrNull() ?: return
        } else mapPyramid?.coordinateAt(position) ?: return
        managers.forEach { it.clearInteractions() }
        manager.openCallout(id, coordinate)
        mutableState.update {
            it.copy(
                clusterMembers = emptyList(),
                layers = managers.map { layer -> layer.state },
                panel = false,
                error = null,
            )
        }
    }

    fun dismissSelection() {
        managers.forEach { it.clearInteractions() }
        mutableState.update {
            it.copy(
                clusterMembers = emptyList(),
                layers = managers.map { layer -> layer.state })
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

    fun create(kind: AnnotationKind) {
        val point = state.value.pressedPoint
        if (!state.value.choosing || state.value.busy) return
        if (kind == AnnotationKind.MARKER && point != null) {
            quickMarker(point)
            return
        }
        start(kind)
        centerMode(kind == AnnotationKind.MARKER)
        if (point != null) addPoint(point)
    }

    fun centerMode(enabled: Boolean) {
        if (state.value.busy || state.value.draft == null) return
        mutableState.update { it.copy(centerMode = enabled, enteredPoint = null) }
    }

    fun manualPoint(point: GeographicCoordinate?) {
        if (!state.value.centerMode || !state.value.newMarker || state.value.busy) return
        if (point != null && !point.isValidMarkerPoint()) return
        mutableState.update { it.copy(enteredPoint = point) }
    }

    fun markerProperties(point: GeographicCoordinate) {
        if (state.value.busy || state.value.draft?.kind != AnnotationKind.MARKER) return
        if (state.value.centerMode) {
            centerMode(false)
            addPoint(point)
        }
        properties(true)
    }

    fun quickMarker(point: GeographicCoordinate) {
        if (state.value.busy || state.value.draft != null || !point.isValidMarkerPoint()) return
        start(AnnotationKind.MARKER)
        placeMarker(point)
    }

    fun placeMarker(point: GeographicCoordinate) {
        if (!state.value.newMarker || state.value.busy || !point.isValidMarkerPoint()) return
        centerMode(false)
        if (state.value.draft?.coordinates?.singleOrNull() != point) addPoint(point)
        save()
    }

    private fun GeographicCoordinate.isValidMarkerPoint() =
        latitude in -90.0..90.0 && longitude in -180.0..180.0

    fun repeatMarker(id: String) {
        if (state.value.busy || state.value.undoMarkerId != id || state.value.draft != null) return
        start(AnnotationKind.MARKER)
        centerMode(true)
    }

    fun undoMarker(id: String) {
        if (state.value.undoMarkerId != id) return
        expireUndo(id)
        if (state.value.busy || state.value.draft != null) return
        mutate { repository.deleteAnnotation(it, id) }
    }

    fun expireUndo(id: String) {
        mutableState.update { if (it.undoMarkerId == id) it.copy(undoMarkerId = null) else it }
    }

    fun start(kind: AnnotationKind) {
        if (state.value.busy) return
        cancelExpansion()
        managers.forEach { it.clearInteractions() }
        mutableState.update {
            it.copy(
                layers = managers.map { layer -> layer.state },
                overlayRevision = it.overlayRevision + 1,
                draft = if (kind == AnnotationKind.MARKER)
                    Annotation(kind = kind, coordinates = emptyList(), color = markerColor, icon = markerIcon)
                else Annotation(kind = kind, coordinates = emptyList()),
                newMarker = kind == AnnotationKind.MARKER,
                undoMarkerId = null,
                choosing = false,
                pressedPoint = null,
                history = emptyList(),
                redoHistory = emptyList(),
                centerMode = false,
                enteredPoint = null,
                discardRequested = false,
                panel = false,
                clusterMembers = emptyList(),
                propertiesOpen = false,
                replacingVertex = null,
                error = null
            )
        }
    }

    fun edit(id: String? = state.value.activeObjectId) {
        if (id == null || state.value.busy || state.value.objectUi(id) == null) return
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        cancelExpansion()
        managers.forEach { it.clearInteractions() }
        mutableState.update {
            it.copy(
                overlayRevision = it.overlayRevision + 1,
                draft = value,
                newMarker = false,
                undoMarkerId = null,
                layers = managers.map { layer -> layer.state },
                history = emptyList(),
                redoHistory = emptyList(),
                centerMode = false,
                enteredPoint = null,
                discardRequested = false,
                propertiesOpen = true,
                replacingVertex = null
            )
        }
    }

    fun moveObject(id: String) {
        if (state.value.busy || state.value.objectUi(id) == null) return
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        if (value.kind != AnnotationKind.MARKER) return
        managers.first { it.kind == value.kind }.beginMove(id)
        mutableState.update { it.copy(layers = managers.map { layer -> layer.state }, error = null) }
    }

    private fun moveObjectTo(id: String, point: MapPoint) {
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        if (state.value.busy || state.value.objectUi(id)?.moving != true || value.kind != AnnotationKind.MARKER) return
        val pyramid = mapPyramid ?: return
        val destination = pyramid.coordinateAt(point) ?: return
        val moved = value.copy(coordinates = listOf(destination), elevations = emptyList())
        managers.first { it.kind == value.kind }.endMove(id)
        if (AnnotationValidation.error(moved) != null) {
            mutableState.update { it.copy(layers = managers.map { layer -> layer.state }, error = Res.string.annotations_invalid) }
            return
        }
        mutableState.update { it.copy(layers = managers.map { layer -> layer.state }) }
        mutate { packageId -> repository.saveAnnotations(packageId, elevations.resolve(packageId, listOf(moved))) }
    }

    fun addPoint(point: GeographicCoordinate) {
        if (state.value.busy || state.value.propertiesOpen) return
        val draft = state.value.draft ?: return
        val index = state.value.replacingVertex
        val points = when {
            index != null -> draft.coordinates.mapIndexed { i, old -> if (i == index) point else old }
            draft.kind == AnnotationKind.MARKER -> listOf(point)
            draft.coordinates.size < AnnotationValidation.MAX_VERTICES -> draft.coordinates + point
            else -> {
                channel.trySend(Res.string.annotations_vertex_limit); return
            }
        }
        val heights = points.mapIndexed { i, coordinate ->
            draft.elevations.getOrNull(i).takeIf { draft.coordinates.getOrNull(i) == coordinate }
        }
        change(draft.copy(coordinates = points, elevations = heights.takeIf { it.any { height -> height != null } }.orEmpty()))
        mutableState.update { it.copy(
            replacingVertex = null,
            markerPlacementVersion = if (draft.kind == AnnotationKind.MARKER && draft.coordinates != points)
                it.markerPlacementVersion + 1 else it.markerPlacementVersion,
        ) }
    }

    private fun change(value: Annotation) {
        val previous = state.value.draft ?: return
        if (state.value.busy || previous == value) return
        mutableState.update {
            it.copy(
                overlayRevision = it.overlayRevision + 1,
                draft = value,
                history = (it.history + previous).takeLast(1000),
                redoHistory = emptyList(),
                error = null
            )
        }
    }

    fun name(value: String) {
        state.value.draft?.let { change(it.copy(name = value.take(120))) }
    }

    fun description(value: String) {
        state.value.draft?.let { change(it.copy(description = value.take(4000))) }
    }

    fun color(value: String) {
        if (Regex("#[0-9a-fA-F]{6}").matches(value)) state.value.draft?.let { change(it.copy(color = value)) }
    }

    fun icon(value: String) {
        if (MarkerIcons.entries.any { it.id == value }) state.value.draft?.let { change(it.copy(icon = value)) }
    }

    fun undo() {
        if (state.value.busy) return
        val previous = state.value.history.lastOrNull() ?: return
        mutableState.update {
            it.copy(
                overlayRevision = it.overlayRevision + 1,
                draft = previous,
                history = it.history.dropLast(1),
                redoHistory = it.redoHistory + listOfNotNull(it.draft),
                replacingVertex = null,
                error = null
            )
        }
    }

    fun redo() {
        if (state.value.busy) return
        val next = state.value.redoHistory.lastOrNull() ?: return
        mutableState.update {
            it.copy(
                overlayRevision = it.overlayRevision + 1,
                draft = next,
                redoHistory = it.redoHistory.dropLast(1),
                history = it.history + listOfNotNull(it.draft),
                replacingVertex = null,
                error = null,
            )
        }
    }

    fun requestDiscard(show: Boolean = true) {
        if (state.value.busy) return
        if (show && state.value.history.isEmpty() && state.value.draft?.coordinates.isNullOrEmpty()) cancel()
        else mutableState.update { it.copy(discardRequested = show) }
    }

    fun removeVertex(index: Int) {
        state.value.draft?.let { value -> change(value.copy(coordinates = value.coordinates.filterIndexed { i, _ -> i != index },
            elevations = value.elevations.filterIndexed { i, _ -> i != index }
                .takeIf { it.any { height -> height != null } }.orEmpty())) }
    }

    fun replaceVertex(index: Int) {
        if (state.value.busy || index !in state.value.draft?.coordinates.orEmpty().indices) return
        mutableState.update { it.copy(replacingVertex = index, propertiesOpen = false) }
    }

    fun properties(show: Boolean) {
        mutableState.update { it.copy(propertiesOpen = show, replacingVertex = null) }
    }

    fun cancel() {
        if (state.value.busy) return
        mutableState.update {
            it.copy(
                overlayRevision = it.overlayRevision + 1,
                draft = null,
                newMarker = false,
                history = emptyList(),
                redoHistory = emptyList(),
                centerMode = false,
                enteredPoint = null,
                discardRequested = false,
                propertiesOpen = false,
                replacingVertex = null,
                error = null
            )
        }
    }

    fun save() {
        val draft = state.value.draft ?: return
        if (AnnotationValidation.error(draft) != null) {
            mutableState.update { it.copy(error = Res.string.annotations_invalid) }; return
        }
        mutate(savedMarker = draft.takeIf { it.kind == AnnotationKind.MARKER }) { id ->
            repository.saveAnnotations(id, elevations.resolve(id, listOf(draft)))
        }
    }

    fun confirmDelete(id: String, show: Boolean) {
        if (state.value.busy || state.value.objectUi(id) == null) return
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        managers.first { it.kind == value.kind }.confirmDelete(id, show)
        mutableState.update { it.copy(layers = managers.map { layer -> layer.state }) }
    }

    fun delete(id: String) {
        if (state.value.objectUi(id)?.deleteConfirmation != true) return
        val value = state.value.source.firstOrNull { it.id == id } ?: return
        mutate {
            repository.deleteAnnotation(
                it,
                value.id
            )
        }
    }

    private fun mutate(savedMarker: Annotation? = null, action: suspend (PackageId) -> PackageResult<Unit>) {
        val id = packageId ?: return
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true) }
        mutation = viewModelScope.launch {
            try {
                val result = action(id)
                ensureActive()
                when (result) {
                    is PackageResult.Success -> {
                        pendingImport = null
                        if (savedMarker != null) rememberStyle(savedMarker)
                        managers.forEach { it.clearInteractions() }
                        mutableState.update {
                            it.copy(
                                overlayRevision = it.overlayRevision + 1,
                                undoMarkerId = savedMarker?.id?.takeIf { _ -> it.newMarker },
                                draft = null,
                                newMarker = false,
                                history = emptyList(),
                                redoHistory = emptyList(),
                                centerMode = false,
                                enteredPoint = null,
                                discardRequested = false,
                                clusterMembers = emptyList(),
                                propertiesOpen = false,
                                geoJsonOpen = false,
                                geoJson = "",
                                replacingVertex = null,
                                layers = managers.map { layer -> layer.state })
                        }
                        refresh()
                        loadCatalog()
                    }

                    is PackageResult.Failure -> channel.send(Res.string.annotations_save_error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                channel.send(Res.string.annotations_save_error)
            } finally {
                if (packageId == id) mutableState.update { it.copy(busy = false) }
            }
        }
    }

    private fun rememberStyle(marker: Annotation) {
        if (markerColor == marker.color && markerIcon == marker.icon) return
        markerColor = marker.color
        markerIcon = marker.icon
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

    fun geoJson(show: Boolean) {
        if (!state.value.busy) mutableState.update {
            it.copy(
                geoJsonOpen = show,
                geoJson = "",
                geoJsonExport = false,
                panel = false
            )
        }
    }

    fun geoJsonText(value: String) {
        if (!state.value.busy && value.length <= AnnotationGeoJson.MAX_BYTES) mutableState.update {
            it.copy(
                geoJson = value,
                error = null
            )
        }
    }

    fun importAnnotations() {
        val text = state.value.geoJson
        if (state.value.busy) return
        mutate { id ->
            val values = try {
                pendingImport?.takeIf { it.first == text }?.second
                    ?: withContext(Dispatchers.Default) {
                        AnnotationImport.decode(text).also {
                            require(it.isNotEmpty()); require(it.all { value ->
                            AnnotationValidation.error(value) == null
                        })
                        }
                            .map { it.copy(id = Uuid.random().toString()) }
                    }.also { pendingImport = text to it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(error = Res.string.annotations_geojson_error) }
                return@mutate PackageResult.Failure(PackageFailure.CorruptData)
            }
            repository.saveAnnotations(id, elevations.resolve(id, values))
        }
    }

    fun exportGeoJson() {
        val id = packageId ?: return
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true) }
        mutation = viewModelScope.launch {
            try {
                val values = mutableListOf<Annotation>()
                var cursor: String? = null
                do {
                    val page = (repository.annotations(
                        id,
                        after = cursor
                    ) as? PackageResult.Success)?.value ?: error("Read failed")
                    values += page.items
                    require(values.size <= AnnotationGeoJson.MAX_FEATURES)
                    cursor = page.nextCursor
                } while (cursor != null)
                val text = withContext(Dispatchers.Default) { AnnotationGeoJson.encode(values) }
                mutableState.update {
                    it.copy(
                        geoJson = text,
                        geoJsonOpen = true,
                        geoJsonExport = true,
                        panel = false
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                channel.send(Res.string.annotations_export_error)
            } finally {
                if (packageId == id) mutableState.update { it.copy(busy = false) }
            }
        }
    }
}

private val MapCameraSnapshot.transformed get() = pitch != 0 || viewport.rotation != 0.0
