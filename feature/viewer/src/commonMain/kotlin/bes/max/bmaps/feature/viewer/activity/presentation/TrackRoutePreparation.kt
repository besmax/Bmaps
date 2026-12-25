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
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class TrackRoutePreparation(
    scope: CoroutineScope,
    private val mutableState: MutableStateFlow<TrackState>,
    private val startPicker: TrackStartPickingSession,
    private val active: TrackLiveSession,
    private val error: (ActivityFailure) -> Unit,
) {
    private val coverage = TrackRouteCoverage(scope) { missing ->
        mutableState.update { it.copy(coverageMissing = missing) }
    }
    private var selected: ActivityRoute? = null
    private var sourcePackage: String? = null

    fun context(packageId: String?) {
        sourcePackage = packageId
    }

    fun mapCoverage(pyramid: TilePyramid?) = coverage.mapCoverage(pyramid, currentRoute())

    suspend fun selectRoute(catalog: TrackRouteCatalog, id: String) {
        catalog.resolve(id) { sourcePackage }?.let { prepare(it) }
    }

    fun startRequest(): ActivityStartRequest {
        val state = mutableState.value
        val selection = selected?.let {
            RouteSelection(
                it, if (state.reverse) RouteDirection.REVERSE else RouteDirection.FORWARD,
                RoutePosition(state.segment, state.edge, state.startFraction)
            )
        }
        return ActivityStartRequest(
            Uuid.random().toString(),
            selected?.name.orEmpty(),
            ActivityProfile.entries[state.profile],
            selection, packageId = sourcePackage
        )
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
                preview = emptyList<TrackLine>().toImmutableList(),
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
        prepare(route)
    }

    fun reverse(value: Boolean) {
        val route = selected ?: return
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
        val position = active.live?.record?.navigation?.checkpoint ?: return
        val display = withContext(Dispatchers.Default) { trackPreview(route).toImmutableList() }
        val length = withContext(Dispatchers.Default) { trackNumber(trackLength(route) / 1000) }
        val selection = withContext(Dispatchers.Default) {
            route.startSelection(routeStartPick(route, position.segmentIndex, position.edgeIndex, position.fraction))
        }
        if (active.navigationRoute !== route || active.live == null) return
        startPicker.discard()
        mutableState.update {
            it.copy(
                correcting = true,
                reverse = active.live?.record?.navigation?.direction == RouteDirection.REVERSE,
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

    private suspend fun prepare(route: ActivityRoute) {
        if (active.live != null || ActivityValidation.route(route) != null) {
            error(ActivityFailure.InvalidInput("route"))
            return
        }
        val length = withContext(Dispatchers.Default) { trackNumber(trackLength(route) / 1000) }
        val display = withContext(Dispatchers.Default) { trackPreview(route).toImmutableList() }
        if (active.live != null) return
        startPicker.discard()
        selected = route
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

    private fun currentRoute() = if (mutableState.value.correcting) active.navigationRoute else selected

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
