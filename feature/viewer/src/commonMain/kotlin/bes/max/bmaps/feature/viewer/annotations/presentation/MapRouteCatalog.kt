/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.repository.ActivityRouteQuery
import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import bes.max.bmaps.domain.activity.route.ActivityRoutePreview
import bes.max.bmaps.feature.viewer.activity.presentation.TrackCoordinate
import bes.max.bmaps.feature.viewer.activity.presentation.TrackLine
import bmaps.feature.viewer.generated.resources.*
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.*

internal class MapRouteCatalog(
    private val session: MapObjectsSession,
    private val routes: ActivityRouteRepository,
) {
    private var request: Job? = null

    fun stop() {
        request?.cancel()
        request = null
        session.update { it.copy(loading = false) }
    }

    fun load(append: Boolean) {
        val owner = session.id?.value ?: return
        val state = session.current
        if (append && (state.loading || !state.more)) return
        val cursor = state.nextId.takeIf { append }
        request?.cancel()
        val job = session.scope.launch(start = CoroutineStart.LAZY) {
            try {
                read(owner, cursor)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                failed()
            } finally {
                if (request === coroutineContext.job) {
                    request = null
                    session.update { it.copy(loading = false) }
                }
            }
        }
        request = job
        session.update { it.copy(loading = true, routeError = null) }
        job.start()
    }

    private suspend fun read(owner: String, cursor: String?) {
        val result = routes.routes(ActivityRouteQuery(afterId = cursor, packageId = owner))
        currentCoroutineContext().ensureActive()
        val page = when (result) {
            is ActivityResult.Failure -> return failed()
            is ActivityResult.Success -> result.value
        }
        val items = page.items.map { MapRouteItem(it.id, it.name, it.segmentCount, it.vertexCount) }
        if (cursor != null) {
            session.update { state ->
                state.copy(
                    catalogRoutes = (state.catalogRoutes + items).distinctBy { it.id }.toImmutableList(),
                    routes = (state.routes + items).toImmutableList(),
                    nextId = page.nextId,
                )
            }
            return
        }

        val catalog = items.toMutableList()
        var next = page.nextId
        while (next != null) {
            val response = routes.routes(ActivityRouteQuery(afterId = next, limit = 500, packageId = owner))
            currentCoroutineContext().ensureActive()
            when (response) {
                is ActivityResult.Failure -> {
                    failed()
                    break
                }
                is ActivityResult.Success -> {
                    catalog += response.value.items.map { MapRouteItem(it.id, it.name, it.segmentCount, it.vertexCount) }
                    next = response.value.nextId
                }
            }
        }
        val lines = catalog.flatMap { preview(it.id) }.toImmutableList()
        currentCoroutineContext().ensureActive()
        session.update { it.copy(
            catalogRoutes = catalog.toImmutableList(),
            routes = items.toImmutableList(),
            nextId = page.nextId,
            mapLines = lines,
        ) }
    }

    private suspend fun preview(id: String): List<TrackLine> {
        val result = routes.get(id)
        currentCoroutineContext().ensureActive()
        val route = (result as? ActivityResult.Success)?.value ?: return emptyList()
        return withContext(Dispatchers.Default) {
            val mandatory = route.segments.size * 2 + route.controlPoints.size * 2
            ActivityRoutePreview.create(route, maxOf(1_000, mandatory)).segments.map { segment ->
                TrackLine(
                    "${route.id}~${segment.sourceSegmentId}",
                    segment.coordinates.map { TrackCoordinate(it.latitude, it.longitude) }.toImmutableList(),
                )
            }
        }
    }

    private fun failed() {
        session.update { it.copy(routeError = Res.string.objects_routes_error) }
    }
}
