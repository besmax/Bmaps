/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.core.sharing.PickedDocument
import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.repository.ActivityRoutePage
import bes.max.bmaps.domain.activity.repository.ActivityRouteQuery
import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class MapObjectsLifetimeTest {
    @Test
    fun cancellationBeforeDispatchReleasesFileAndAllowsRetry() = runTest {
        fixture { model, _ ->
            var released = 0
            model.pick(PickedDocument("map.gpx", { error("Cancelled before open") }, { released++ }))
            model.cancel()
            runCurrent()
            assertEquals(1, released)
            assertFalse(model.state.value.busy)
            model.beginImport()
            model.text("retry")
            assertEquals("retry", model.state.value.text)
        }
    }

    @Test
    fun returningToSameMapDoesNotRestorePreparedWrites() = runTest {
        fixture { model, _ ->
            model.beginImport()
            model.text("""<gpx version="1.1"><wpt lat="50" lon="30"/></gpx>""")
            model.prepareText()
            model.state.first { !it.busy }
            assertTrue(model.state.value.prepared)
            model.context(PackageId("a"))
            assertTrue(model.state.value.prepared)
            model.context(PackageId("b"))
            model.context(PackageId("a"))
            assertFalse(model.state.value.prepared)
            assertFalse(model.state.value.importOpen)
            assertEquals(0, model.state.value.objectCount)
        }
    }

    @Test
    fun lateCatalogCannotReplaceNewSessionEvenForSameMap() = runTest {
        fixture { model, routes ->
            model.refresh()
            runCurrent()
            model.context(PackageId("b"))
            model.context(PackageId("a"))
            model.refresh()
            runCurrent()
            routes.firstPage.complete(Unit)
            runCurrent()
            assertFalse(model.state.value.loading)
            assertNull(model.state.value.routeError)
        }
    }

    @Test
    fun clearedSelectionIgnoresLateFailure() = runTest {
        fixture { model, routes ->
            model.select("first")
            runCurrent()
            model.clearSelection()
            routes.selection.complete(Unit)
            runCurrent()
            assertNull(model.state.value.routeError)
        }
    }

    @Test
    fun editingPreparedInputKeepsTheDialogOpenAndRetiresTheSummary() = runTest {
        fixture { model, _ ->
            model.beginImport()
            model.text("""<gpx version="1.1"><wpt lat="50" lon="30"/></gpx>""")
            model.prepareText()
            model.state.first { !it.busy }
            assertTrue(model.state.value.prepared)
            model.text("new input")
            assertTrue(model.state.value.importOpen)
            assertFalse(model.state.value.prepared)
            assertEquals(0, model.state.value.pointCount)
        }
    }

    private suspend fun TestScope.fixture(block: suspend (MapObjectsViewModel, Routes) -> Unit) {
        withAnnotationOwner { owner ->
            val routes = Routes()
            val model = MapObjectsViewModel(routes, Objects, AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.context(PackageId("a"))
            try {
                block(model, routes)
            } finally {
                routes.firstPage.complete(Unit)
                routes.selection.complete(Unit)
            }
        }
    }

    private class Routes : ActivityRouteRepository {
        val firstPage = CompletableDeferred<Unit>()
        val selection = CompletableDeferred<Unit>()
        private var calls = 0

        override suspend fun routes(query: ActivityRouteQuery): ActivityResult<ActivityRoutePage> {
            if (++calls > 1) return ActivityResult.Success(ActivityRoutePage(emptyList(), null))
            withContext(NonCancellable) { firstPage.await() }
            return ActivityResult.Failure(ActivityFailure.StorageUnavailable)
        }

        override suspend fun get(id: String): ActivityResult<ActivityRoute> {
            withContext(NonCancellable) { selection.await() }
            return ActivityResult.Failure(ActivityFailure.NotFound)
        }

        override suspend fun saveImported(routes: List<ActivityRoute>) = error("Unexpected import")
        override suspend fun save(route: ActivityRoute, expectedRevision: Long?) = error("Unexpected save")
        override suspend fun derive(activityId: String, routeId: String) = error("Unexpected derive")
        override suspend fun delete(id: String) = error("Unexpected delete")
    }

    private object Objects : AnnotationRepository {
        override suspend fun saveAnnotations(packageId: PackageId, annotations: List<Annotation>) = error("Unexpected save")
        override suspend fun annotations(packageId: PackageId, bounds: BoundingBox?, after: String?) = error("Unexpected query")
        override suspend fun deleteAnnotation(packageId: PackageId, id: String) = error("Unexpected delete")
    }
}
