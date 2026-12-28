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
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.core.sharing.PickedDocument
import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class MapObjectsViewModel(
    private val routes: ActivityRouteRepository,
    private val annotations: AnnotationRepository,
    private val elevations: AnnotationElevationResolver,
) : ViewModel() {
    private val mutableState = MutableStateFlow(MapObjectsState())
    internal val state = mutableState.asStateFlow()
    private val channel = Channel<Pair<Job, MapObjectsEvent>>(Channel.BUFFERED)
    internal val events = channel.receiveAsFlow().mapNotNull { (owner, event) ->
        event.takeIf { owner.isActive }
    }
    private val markerRetries = mutableMapOf<PackageId, ArrayDeque<MapMarkerRetry>>()
    private var session = newSession(null)

    fun context(id: PackageId?) {
        if (session.id == id) return
        val previous = session
        previous.close()
        session = newSession(id)
        mutableState.value = MapObjectsState(hasPackage = id != null)
        previous.imports.retire { owner, retry ->
            markerRetries.getOrPut(owner) { ArrayDeque() }.addLast(retry)
            restoreMarkers()
        }
        restoreMarkers()
    }

    fun refresh() = session.catalog.load(append = false)
    fun more() = session.catalog.load(append = true)
    fun select(id: String) {
        if (!state.value.busy) session.selection.select(id, fit = true)
    }

    fun mapSelect(id: String, coordinate: GeographicCoordinate? = null) {
        if (!state.value.busy) session.selection.select(id, fit = false, coordinate = coordinate)
    }

    fun fitted() = mutableState.update { it.copy(fitSelection = false) }
    fun callout(show: Boolean) = mutableState.update { it.copy(callout = show && it.selection != null) }
    fun clearSelection() = session.selection.clear()
    fun editRoute() = session.selection.editRoute()
    fun routeName(value: String) = session.selection.routeName(value)
    fun routeDescription(value: String) = session.selection.routeDescription(value)
    fun dismissRouteAction() = session.selection.dismissRouteAction()
    fun confirmRouteDelete() = session.selection.confirmRouteDelete()
    fun saveRoute() = session.selection.saveRoute()
    fun deleteRoute() = session.selection.deleteRoute()

    fun beginImport() = session.imports.beginImport()
    fun text(value: String) = session.imports.text(value)
    fun closeImport() {
        session.imports.closeImport()
        restoreMarkers()
    }
    fun cancel() = session.imports.cancel()
    fun nativeFailure() = session.imports.nativeFailure()
    fun pick(document: PickedDocument) = session.imports.pick(document)
    fun prepareText() = session.imports.prepareText()
    fun confirmImport() = session.imports.confirmImport()

    private fun restoreMarkers() {
        val id = session.id ?: return
        val queue = markerRetries[id] ?: return
        if (state.value.importOpen || state.value.busy) return
        val retry = queue.removeFirst()
        if (queue.isEmpty()) markerRetries.remove(id)
        session.imports.restore(retry)
    }

    private fun routesCommitted(owner: PackageId) {
        if (session.id == owner) refresh()
    }

    private fun newSession(id: PackageId?) = MapObjectsSession(
        id, viewModelScope, mutableState, channel, routes, annotations, elevations, ::restoreMarkers, ::routesCommitted,
    )
}
