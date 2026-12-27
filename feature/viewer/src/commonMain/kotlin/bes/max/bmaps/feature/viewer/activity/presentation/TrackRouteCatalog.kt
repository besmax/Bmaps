/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.model.packageRouteId
import bes.max.bmaps.domain.activity.model.routePackageId
import bes.max.bmaps.domain.activity.repository.ActivityRouteQuery
import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import kotlin.uuid.Uuid
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*

internal class TrackRouteCatalog(
    private val routes: ActivityRouteRepository,
    private val mutableState: MutableStateFlow<TrackState>,
    private val error: (ActivityFailure) -> Unit,
) {
    private var nextRoute: String? = null

    suspend fun load(append: Boolean) {
        if (append && nextRoute == null) return
        val query = ActivityRouteQuery(afterId = nextRoute.takeIf { append })
        val result = routes.routes(query)
        currentCoroutineContext().ensureActive()
        when (result) {
            is ActivityResult.Failure -> error(result.reason)
            is ActivityResult.Success -> {
                nextRoute = result.value.nextId
                val items = result.value.items.map {
                    TrackRouteItem(
                        it.id,
                        it.name,
                        it.segmentCount,
                        it.vertexCount
                    )
                }
                mutableState.update {
                    it.copy(
                        routes = (if (append) it.routes + items else items).toImmutableList(),
                        moreRoutes = nextRoute != null
                    )
                }
            }
        }
    }

    suspend fun resolve(id: String, sourcePackage: String?): TrackRouteDraft? {
        val result = routes.get(id)
        currentCoroutineContext().ensureActive()
        val route = when (result) {
            is ActivityResult.Failure -> {
                error(result.reason)
                return null
            }
            is ActivityResult.Success -> result.value
        }
        if (sourcePackage == null || routePackageId(route.id) != null) return TrackRouteDraft(route)
        val copy = route.copy(id = packageRouteId(sourcePackage, Uuid.random().toString()), revision = 0)
        return TrackRouteDraft(copy, requiresImport = true)
    }

    suspend fun saveCopy(route: ActivityRoute): Boolean {
        val saved = routes.saveImported(listOf(route))
        currentCoroutineContext().ensureActive()
        return when (saved) {
            is ActivityResult.Failure -> {
                error(saved.reason)
                false
            }
            is ActivityResult.Success -> true
        }
    }
}
