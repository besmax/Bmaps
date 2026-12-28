/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.model.ActivityValidation
import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import bes.max.bmaps.domain.activity.route.ActivityRoutePreview
import bes.max.bmaps.feature.viewer.activity.presentation.TrackCoordinate
import bes.max.bmaps.feature.viewer.activity.presentation.TrackLine
import bes.max.bmaps.feature.viewer.activity.presentation.trackLength
import bes.max.bmaps.feature.viewer.activity.presentation.trackNumber
import bmaps.feature.viewer.generated.resources.*
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.*

internal class MapRouteActions(
    private val session: MapObjectsSession,
    private val routes: ActivityRouteRepository,
) {
    private var selectionJob: Job? = null
    private var selectedRoute: ActivityRoute? = null

    fun select(id: String, fit: Boolean, coordinate: GeographicCoordinate? = null) {
        selectionJob?.cancel()
        selectionJob = session.scope.launch {
            val result = routes.get(id)
            ensureActive()
            val route = (result as? ActivityResult.Success)?.value
            val display = route?.let { withContext(Dispatchers.Default) { it.displayAt(coordinate) } }
            ensureActive()
            if (display == null) {
                session.update { it.copy(routeError = Res.string.objects_routes_error) }
                return@launch
            }
            selectedRoute = route
            session.update {
                it.copy(
                    selection = display,
                    fitSelection = fit,
                    callout = true,
                    routeError = null,
                    editingRoute = false,
                    deletingRoute = false,
                    routeActionError = null,
                )
            }
            session.send(MapObjectsEvent.Selected(id))
        }
    }

    fun clear() {
        selectionJob?.cancel()
        selectedRoute = null
        session.update {
            it.copy(
                selection = null,
                fitSelection = false,
                callout = false,
                editingRoute = false,
                deletingRoute = false,
                routeActionError = null,
                routeName = "",
                routeDescription = "",
            )
        }
    }

    fun editRoute() {
        val route = selectedRoute ?: return
        if (session.current.busy) return
        session.update {
            it.copy(
                editingRoute = true,
                deletingRoute = false,
                routeName = route.name,
                routeDescription = route.description,
                routeActionError = null,
            )
        }
    }

    fun routeName(value: String) {
        if (!session.current.busy && value.length <= 120) session.update { it.copy(routeName = value) }
    }

    fun routeDescription(value: String) {
        if (!session.current.busy && value.length <= 4000) session.update { it.copy(routeDescription = value) }
    }

    fun dismissRouteAction() {
        if (session.current.busy) return
        session.update { it.copy(editingRoute = false, deletingRoute = false, routeActionError = null) }
    }

    fun confirmRouteDelete() {
        if (session.current.busy || selectedRoute == null) return
        session.update { it.copy(deletingRoute = true, editingRoute = false, routeActionError = null) }
    }

    fun saveRoute() = routeWork { route ->
        if (!session.current.editingRoute || route.revision == Long.MAX_VALUE) return@routeWork
        val updated = route.copy(
            revision = route.revision + 1,
            name = session.current.routeName.trim(),
            description = session.current.routeDescription,
        )
        if (withContext(Dispatchers.Default) { ActivityValidation.route(updated) } != null) {
            session.update { it.copy(routeActionError = Res.string.annotations_invalid) }
            return@routeWork
        }
        when (val result = routes.save(updated, route.revision)) {
            is ActivityResult.Failure -> session.update { it.copy(routeActionError = Res.string.annotations_save_error) }
            is ActivityResult.Success -> {
                if (selectedRoute !== route) return@routeWork
                val saved = result.value
                selectedRoute = saved
                session.update { state ->
                    state.copy(
                        editingRoute = false,
                        selection = state.selection?.copy(
                            name = saved.name,
                            display = state.selection.display.copy(name = saved.name, description = saved.description),
                            revision = saved.revision,
                        ),
                        catalogRoutes = state.catalogRoutes.renamed(saved),
                        routes = state.routes.renamed(saved),
                    )
                }
            }
        }
    }

    fun deleteRoute() = routeWork { route ->
        if (!session.current.deletingRoute) return@routeWork
        when (routes.delete(route.id)) {
            is ActivityResult.Failure -> session.update { it.copy(routeActionError = Res.string.annotations_save_error) }
            is ActivityResult.Success -> {
                if (selectedRoute !== route) return@routeWork
                clear()
                session.update { it.copy(catalogRoutes = it.catalogRoutes.filterNot { item -> item.id == route.id }.toImmutableList(),
                    routes = it.routes.filterNot { item -> item.id == route.id }.toImmutableList(),
                    mapLines = it.mapLines.filterNot { line -> line.id.substringBefore('~') == route.id }.toImmutableList()) }
                session.catalog.load(append = false)
            }
        }
    }

    private fun List<MapRouteItem>.renamed(route: ActivityRoute) =
        map { if (it.id == route.id) it.copy(name = route.name) else it }.toImmutableList()

    private fun routeWork(block: suspend (ActivityRoute) -> Unit) {
        val route = selectedRoute ?: return
        if (session.current.busy) return
        selectionJob?.cancel()
        session.catalog.stop()
        session.update { it.copy(busy = true, loading = false, routeActionError = null) }
        session.scope.launch {
            try {
                block(route)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                session.update { it.copy(routeActionError = Res.string.annotations_save_error) }
            } finally {
                session.finishWork()
            }
        }
    }

    private fun ActivityRoute.displayAt(coordinate: GeographicCoordinate?): MapRouteSelection? {
        if (ActivityValidation.route(this) != null) return null
        val anchor = coordinate ?: segments.first().vertices.first().coordinate
        val elevation = segments.asSequence().flatMap { it.vertices.asSequence() }
            .firstOrNull { it.coordinate == anchor }?.elevation?.meters
        val lines = ActivityRoutePreview.create(this).segments.map { segment ->
            TrackLine(
                "$id~${segment.sourceSegmentId}",
                segment.coordinates.map { TrackCoordinate(it.latitude, it.longitude) }.toImmutableList(),
            )
        }
        return MapRouteSelection(
            id, name, trackNumber(trackLength(this) / 1000), lines.toImmutableList(),
            MapObjectCalloutDisplay(id, name, description, Res.string.annotations_lines),
            TrackCoordinate(anchor.latitude, anchor.longitude), elevation, revision,
        )
    }
}
