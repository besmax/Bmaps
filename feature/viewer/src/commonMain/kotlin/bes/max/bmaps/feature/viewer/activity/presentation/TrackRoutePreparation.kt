/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityProfile
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.model.ActivityValidation
import bes.max.bmaps.domain.activity.model.ElevationMeasurement
import bes.max.bmaps.domain.activity.model.RouteDirection
import bes.max.bmaps.domain.activity.model.RoutePosition
import bes.max.bmaps.domain.activity.model.RouteSelection
import bes.max.bmaps.domain.activity.model.RouteVertex
import bes.max.bmaps.domain.activity.recording.ActivityStartRequest
import bes.max.bmaps.domain.activity.route.ActivityRouteAdapter
import bes.max.bmaps.domain.activity.route.ActivityRoutePreview
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationValidation
import bmaps.feature.viewer.generated.resources.*
import kotlin.uuid.Uuid
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class TrackRoutePreparation(
    scope: CoroutineScope,
    private val mutableState: MutableStateFlow<TrackState>,
    private val startPicker: TrackStartPickingSession,
    private val active: TrackLiveSession,
    private val operations: TrackOperations,
    private val error: (ActivityFailure) -> Unit,
) {
    private val coverage = TrackRouteCoverage(scope) { missing ->
        mutableState.update { it.copy(coverageMissing = missing) }
    }
    private var selected: TrackRouteDraft? = null
    private var sourcePackage: String? = null

    fun context(packageId: String?) {
        if (sourcePackage == packageId) return
        sourcePackage = packageId
        if (active.live != null) return
        operations.cancelLoad()
        if (mutableState.value.preparing || mutableState.value.choosing) collapse()
    }

    fun mapCoverage(pyramid: TilePyramid?) = coverage.mapCoverage(pyramid, currentRoute())

    fun collapse() {
        operations.cancelLoad()
        clearSelection()
        mutableState.update {
            it.copy(expanded = false, menu = false, preparing = false, choosing = false, correcting = false, details = false)
        }
    }

    fun sessionChanged() {
        operations.cancelLoad()
        val state = mutableState.value
        if (state.preparing || state.choosing || state.correcting) {
            clearSelection()
            mutableState.update { it.copy(preparing = false, choosing = false, correcting = false) }
        }
    }

    fun navigationChanged() {
        if (active.live != null) operations.cancelLoad()
        if (mutableState.value.correcting) {
            clearSelection()
            mutableState.update { it.copy(correcting = false) }
        }
    }

    fun started() {
        clearSelection()
        mutableState.update {
            it.copy(preparing = false, choosing = false, expanded = false, menu = false, following = true, error = null)
        }
    }

    fun navigationApplied() {
        if (mutableState.value.correcting) clearSelection()
        mutableState.update { it.copy(correcting = false, error = null) }
    }

    fun chooseRoutes(): Boolean {
        if (active.live != null || mutableState.value.busy) return false
        clearSelection()
        mutableState.update {
            it.copy(
                menu = false,
                choosing = true,
                moreRoutes = false,
                expanded = true,
                preparing = false,
                correcting = false,
                error = null,
                routes = persistentListOf()
            )
        }
        return true
    }

    suspend fun selectRoute(catalog: TrackRouteCatalog, id: String) {
        catalog.resolve(id, sourcePackage)?.let { prepare(it) }
    }

    fun startRequest(): ActivityStartRequest {
        val state = mutableState.value
        val selection = selected?.route?.let {
            RouteSelection(
                it, if (state.reverse) RouteDirection.REVERSE else RouteDirection.FORWARD,
                RoutePosition(state.segment, state.edge, state.startFraction)
            )
        }
        return ActivityStartRequest(
            Uuid.random().toString(),
            selected?.route?.name.orEmpty(),
            ActivityProfile.entries[state.profile],
            selection, packageId = sourcePackage
        )
    }

    suspend fun savePendingCopy(catalog: TrackRouteCatalog): Boolean {
        val draft = selected ?: return true
        if (!draft.requiresImport) return true
        val saved = catalog.saveCopy(draft.route)
        if (selected !== draft || active.live != null) return false
        return when (saved) {
            is ActivityResult.Failure -> {
                error(saved.reason)
                false
            }
            is ActivityResult.Success -> {
                selected = TrackRouteDraft(draft.route)
                true
            }
        }
    }

    fun prepareFree() {
        if (active.live != null || mutableState.value.busy) return
        if (sourcePackage == null) {
            mutableState.update { it.copy(expanded = true, error = Res.string.track_needs_map) }
            return
        }
        startPicker.discard()
        selected = null
        coverage.update(currentRoute())
        mutableState.update {
            it.copy(
                menu = false,
                expanded = true,
                preparing = true,
                choosing = false,
                route = null,
                preview = persistentListOf(),
                start = null,
                correcting = false,
                error = null
            )
        }
    }

    suspend fun followAnnotation(annotation: Annotation) {
        if (annotation.kind != AnnotationKind.LINE || AnnotationValidation.error(annotation) != null || active.live != null) return
        val route = withContext(Dispatchers.Default) {
            ActivityRouteAdapter.line(
                Uuid.random().toString(),
                annotation.name,
                annotation.coordinates.mapIndexed { index, coordinate ->
                    RouteVertex(
                        coordinate,
                        annotation.elevations.getOrNull(index)
                            ?.let { ElevationMeasurement(it.meters, it.verticalReference) })
                },
                annotation.description
            )
        }
        prepare(TrackRouteDraft(route))
    }

    fun reverse(value: Boolean) {
        val route = selected?.route ?: return
        val segment = if (value) route.segments.lastIndex else 0
        val edge = if (value) route.segments[segment].vertices.lastIndex - 1 else 0
        startPicker.discard()
        val pick = routeStartPick(route, segment, edge, if (value) 1.0 else 0.0)
        mutableState.update { it.copy(reverse = value, start = route.startSelection(pick)) }
    }

    fun segment(index: Int) {
        val route = currentRoute() ?: return
        if (index in route.segments.indices) selectEdge(route, index, 0)
    }

    fun edge(index: Int) {
        val route = currentRoute() ?: return
        val segment = mutableState.value.segment
        val vertices = route.segments.getOrNull(segment)?.vertices ?: return
        if (index in 0 until vertices.lastIndex) selectEdge(route, segment, index)
    }

    suspend fun correct() {
        val route = active.navigationRoute ?: return
        val navigation = active.live?.record?.navigation ?: return
        if (route.id != navigation.routeId || route.revision != navigation.routeRevision) return
        val position = navigation.checkpoint
        val display = withContext(Dispatchers.Default) { trackPreview(route).toImmutableList() }
        val length = withContext(Dispatchers.Default) { trackNumber(trackLength(route) / 1000) }
        val selection = withContext(Dispatchers.Default) {
            route.startSelection(routeStartPick(route, position.segmentIndex, position.edgeIndex, position.fraction))
        }
        val current = active.live?.record?.navigation ?: return
        if (active.navigationRoute !== route || current.routeId != route.id ||
            current.routeRevision != route.revision || current.direction != navigation.direction) return
        startPicker.discard()
        mutableState.update {
            it.copy(
                correcting = true,
                choosing = false,
                reverse = navigation.direction == RouteDirection.REVERSE,
                preparing = false,
                expanded = true,
                start = selection,
                preview = display,
                route = TrackRouteDisplay(
                    route.name,
                    length,
                    route.segments.size
                )
            )
        }
        coverage.update(currentRoute())
    }

    fun pickStart(point: MapPoint, camera: MapCameraSnapshot, density: Float) {
        startPicker.pick(currentRoute() ?: return, point, camera, density)
    }

    private suspend fun prepare(draft: TrackRouteDraft) {
        val route = draft.route
        if (active.live != null || ActivityValidation.route(route) != null) {
            error(ActivityFailure.InvalidInput("route"))
            return
        }
        val length = withContext(Dispatchers.Default) { trackNumber(trackLength(route) / 1000) }
        val display = withContext(Dispatchers.Default) { trackPreview(route).toImmutableList() }
        if (active.live != null) return
        startPicker.discard()
        selected = draft
        mutableState.update {
            it.copy(
                menu = false,
                choosing = false,
                preparing = true,
                correcting = false,
                expanded = true,
                preview = display,
                reverse = false,
                start = route.startSelection(routeStartPick(route, 0, 0, 0.0)),
                route = TrackRouteDisplay(
                    route.name,
                    length,
                    route.segments.size
                ),
                error = null
            )
        }
        coverage.update(currentRoute())
    }

    private fun clearSelection() {
        selected = null
        startPicker.discard()
        coverage.update(null)
        mutableState.update {
            it.copy(route = null, start = null, preview = persistentListOf(), coverageMissing = false)
        }
    }

    private fun currentRoute() = if (mutableState.value.correcting) active.navigationRoute else selected?.route

    private fun selectEdge(route: ActivityRoute, segment: Int, edge: Int) {
        startPicker.discard()
        val pick = routeStartPick(route, segment, edge, mutableState.value.startFraction)
        mutableState.update { it.copy(start = route.startSelection(pick)) }
    }
}

internal fun trackPreview(route: ActivityRoute): List<TrackLine> =
    ActivityRoutePreview.create(route).segments.map { segment ->
        TrackLine(
            segment.sourceSegmentId,
            segment.coordinates.map { TrackCoordinate(it.latitude, it.longitude) }.toImmutableList()
        )
    }
