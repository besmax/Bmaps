/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

internal class MapObjectsSession(
    val id: PackageId?,
    parent: CoroutineScope,
    private val state: MutableStateFlow<MapObjectsState>,
    private val events: Channel<Pair<Job, MapObjectsEvent>>,
    routes: ActivityRouteRepository,
    annotations: AnnotationRepository,
    elevations: AnnotationElevationResolver,
    private val onIdle: () -> Unit,
    routesCommitted: (PackageId) -> Unit,
) {
    private val lifetime = SupervisorJob(parent.coroutineContext.job)
    val scope = CoroutineScope(parent.coroutineContext + lifetime)
    val current: MapObjectsState get() = state.value
    val catalog = MapRouteCatalog(this, routes)
    val selection = MapRouteActions(this, routes)
    val imports = MapObjectImport(this, routes, annotations, elevations, routesCommitted)

    fun update(change: (MapObjectsState) -> MapObjectsState) {
        if (lifetime.isActive) state.update(change)
    }

    fun finishWork() {
        if (!lifetime.isActive) return
        state.update { it.copy(busy = false) }
        onIdle()
    }

    suspend fun send(event: MapObjectsEvent) {
        currentCoroutineContext().ensureActive()
        events.send(lifetime to event)
    }

    fun close() {
        lifetime.cancel()
    }
}
