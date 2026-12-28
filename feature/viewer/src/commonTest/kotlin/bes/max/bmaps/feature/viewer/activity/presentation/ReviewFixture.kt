/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.core.sharing.SharedDocumentStore
import bes.max.bmaps.core.sharing.SharingLocation
import bes.max.bmaps.domain.activity.exchange.ActivityExporter
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.repository.ActivityRoutePage
import bes.max.bmaps.domain.activity.repository.ActivityRouteQuery
import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import kotlin.random.Random
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

internal suspend fun ReviewViewModel.openLoaded(id: String) {
    open(id)
    val loaded = state.first { !it.loading }
    assertEquals(id, loaded.activityId)
    assertEquals(id, loaded.name)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun review(immediate: Boolean = false, block: suspend TestScope.(ReviewViewModel, ReviewRecords) -> Unit) = runTest {
    Dispatchers.setMain(if (immediate) UnconfinedTestDispatcher(testScheduler) else StandardTestDispatcher(testScheduler))
    val root = Path(SystemTemporaryDirectory, "review-${Random.nextLong().toULong()}")
    val owner = ViewModelStore()
    val records = ReviewRecords()
    val model = ReviewViewModel(
        ActivityReviewReader(records), records, ActivityExporter(records, ReviewRoutes()),
        SharedDocumentStore(SharingLocation(root.toString())),
    )
    owner.put("review", model)
    try {
        model.openLoaded("first")
        block(model, records)
    } finally {
        records.cursor.complete(Unit)
        records.mutation.complete(Unit)
        owner.clear()
        runCurrent()
        Dispatchers.resetMain()
        if (SystemFileSystem.exists(root)) {
            SystemFileSystem.list(root).forEach { SystemFileSystem.delete(it) }
            SystemFileSystem.delete(root)
        }
    }
}

private class ReviewRoutes : ActivityRouteRepository {
    override suspend fun get(id: String): ActivityResult<ActivityRoute> = error("unused")
    override suspend fun save(route: ActivityRoute, expectedRevision: Long?): ActivityResult<ActivityRoute> = error("unused")
    override suspend fun derive(activityId: String, routeId: String): ActivityResult<ActivityRoute?> = ActivityResult.Success(null)
    override suspend fun delete(id: String): ActivityResult<Unit> = error("unused")
    override suspend fun routes(query: ActivityRouteQuery): ActivityResult<ActivityRoutePage> = error("unused")
    override suspend fun saveImported(routes: List<ActivityRoute>): ActivityResult<Unit> = error("unused")
}
