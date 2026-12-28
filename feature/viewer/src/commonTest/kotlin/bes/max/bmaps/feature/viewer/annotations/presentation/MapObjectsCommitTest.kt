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
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class MapObjectsCommitTest {
    @Test
    fun acknowledgedRouteCommitCannotBeSubmittedAgainAfterCancellation() = runTest {
        fixture(markers = false) { model, store ->
            model.confirmImport()
            runCurrent()
            assertEquals(1, store.commits)
            model.cancel()
            store.saved.complete(Unit)
            runCurrent()
            assertFalse(model.state.value.prepared)
            model.confirmImport()
            runCurrent()
            assertEquals(1, store.commits)
        }
    }

    @Test
    fun markerRetryIsOnlyAvailableToTheOriginalPackage() = runTest {
        fixture(markers = true) { model, store ->
            store.saved.complete(Unit)
            model.confirmImport()
            runCurrent()
            assertTrue(model.state.value.partial)
            model.context(PackageId("b"))
            assertFalse(model.state.value.importOpen)
            model.context(PackageId("a"))
            assertTrue(model.state.value.partial)
            assertTrue(model.state.value.importOpen)
            model.confirmImport()
            runCurrent()
            assertFalse(model.state.value.importOpen)
            assertEquals(1, store.commits)
            assertEquals(2, store.markers.size)
            assertEquals(store.markers.first(), store.markers.last())
        }
    }

    @Test
    fun completedImportEventCannotOpenAnotherMapsPanel() = runTest {
        fixture(markers = false) { model, store ->
            store.saved.complete(Unit)
            model.confirmImport()
            runCurrent()
            model.context(PackageId("b"))
            val event = async { model.events.first() }
            runCurrent()
            assertFalse(event.isCompleted)
            event.cancel()
        }
    }

    @Test
    fun lateRouteCommitCannotAttachMarkersToANewDraft() = runTest {
        fixture(markers = true) { model, store ->
            model.confirmImport()
            runCurrent()
            assertEquals(1, store.commits)
            model.context(PackageId("b"))
            model.context(PackageId("a"))
            model.beginImport()
            model.text("""<gpx version="1.1"><wpt lat="10" lon="11"/></gpx>""")
            model.prepareText()
            model.state.first { !it.busy }
            store.saved.complete(Unit)
            runCurrent()
            model.confirmImport()
            runCurrent()
            assertEquals(10.0, store.latitude)
        }
    }

    @Test
    fun routeAcknowledgementAfterSessionCloseKeepsOnlyTheMarkers() = runTest {
        fixture(markers = true) { model, store ->
            model.confirmImport()
            runCurrent()
            model.context(PackageId("b"))
            store.saved.complete(Unit)
            runCurrent()
            assertFalse(model.state.value.importOpen)
            model.context(PackageId("a"))
            assertTrue(model.state.value.partial)
            model.confirmImport()
            runCurrent()
            assertEquals(1, store.commits)
            assertEquals(1, store.markers.size)
        }
    }

    @Test
    fun successfulMarkerCommitAfterSessionCloseDoesNotOfferRetry() = runTest {
        fixture(markers = true) { model, store ->
            store.saved.complete(Unit)
            store.markerGate = CompletableDeferred()
            model.confirmImport()
            runCurrent()
            assertTrue(model.state.value.partial)
            model.context(PackageId("b"))
            store.markerGate?.complete(true)
            runCurrent()
            model.context(PackageId("a"))
            assertFalse(model.state.value.importOpen)
            assertEquals(1, store.markers.size)
        }
    }

    @Test
    fun cancelledMarkerFailureKeepsRetryWithoutNewError() = runTest {
        fixture(markers = true) { model, store ->
            store.saved.complete(Unit)
            store.markerGate = CompletableDeferred()
            model.confirmImport()
            runCurrent()
            model.cancel()
            store.markerGate?.complete(false)
            runCurrent()
            assertTrue(model.state.value.partial)
            assertNull(model.state.value.error)
        }
    }

    @Test
    fun confirmedMarkerWriteStillRefreshesCurrentMapAfterCancel() = runTest {
        fixture(markers = true) { model, store ->
            store.saved.complete(Unit)
            store.markerGate = CompletableDeferred()
            model.confirmImport()
            runCurrent()
            model.cancel()
            store.markerGate?.complete(true)
            runCurrent()
            val event = async { model.events.first() }
            runCurrent()
            try {
                assertTrue(event.isCompleted)
                assertEquals(MapObjectsEvent.Imported, event.await())
            } finally {
                event.cancel()
            }
        }
    }

    @Test
    fun deferredRetryAppearsOnceTheNewImportIsFinished() = runTest {
        fixture(markers = true) { model, store ->
            model.confirmImport()
            runCurrent()
            model.context(PackageId("b"))
            model.context(PackageId("a"))
            model.beginImport()
            model.text("""<gpx version="1.1"><wpt lat="10" lon="11"/></gpx>""")
            model.prepareText()
            model.state.first { !it.busy }
            store.saved.complete(Unit)
            runCurrent()
            assertFalse(model.state.value.partial)
            store.markerGate = CompletableDeferred(true)
            model.confirmImport()
            runCurrent()
            assertEquals(10.0, store.latitude)
            assertTrue(model.state.value.partial)
            model.confirmImport()
            runCurrent()
            assertEquals(50.0, store.latitude)
            assertFalse(model.state.value.importOpen)
        }
    }

    @Test
    fun acknowledgedRouteCommitRefreshesReopenedPackageWithoutSelectingIt() = runTest {
        fixture(markers = false) { model, store ->
            model.confirmImport()
            runCurrent()
            model.context(PackageId("b"))
            model.context(PackageId("a"))
            model.refresh()
            runCurrent()
            assertEquals(1, store.catalogReads)
            store.saved.complete(Unit)
            runCurrent()
            assertEquals(2, store.catalogReads)
            assertNull(model.state.value.selection)
        }
    }

    private suspend fun TestScope.fixture(markers: Boolean, block: suspend (MapObjectsViewModel, Store) -> Unit) {
        withAnnotationOwner { owner ->
            val store = Store()
            val model = MapObjectsViewModel(store, store, AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            try {
                model.context(PackageId("a"))
                model.beginImport()
                val marker = if (markers) """<wpt lat="50" lon="30"/>""" else ""
                model.text(
                    """<gpx version="1.1">$marker<trk><trkseg>""" +
                        """<trkpt lat="50" lon="30"/><trkpt lat="51" lon="31"/></trkseg></trk></gpx>""",
                )
                model.prepareText()
                model.state.first { !it.busy }
                assertTrue(model.state.value.prepared)
                block(model, store)
            } finally {
                store.markerGate?.complete(false)
                store.saved.complete(Unit)
            }
        }
    }

    private class Store : ActivityRouteRepository, AnnotationRepository {
        val saved = CompletableDeferred<Unit>()
        var markerGate: CompletableDeferred<Boolean>? = null
        var commits = 0
        var catalogReads = 0
        var latitude: Double? = null
        val markers = mutableListOf<List<String>>()

        override suspend fun saveImported(routes: List<ActivityRoute>): ActivityResult<Unit> {
            commits++
            withContext(NonCancellable) { saved.await() }
            return ActivityResult.Success(Unit)
        }

        override suspend fun saveAnnotations(packageId: PackageId, annotations: List<Annotation>): PackageResult<Unit> {
            assertEquals(PackageId("a"), packageId)
            latitude = annotations.first().coordinates.first().latitude
            markers += annotations.map { it.id }
            val success = markerGate?.let { withContext(NonCancellable) { it.await() } } ?: (markers.size > 1)
            return if (!success) PackageResult.Failure(PackageFailure.CorruptData) else PackageResult.Success(Unit)
        }

        override suspend fun routes(query: ActivityRouteQuery): ActivityResult<ActivityRoutePage> {
            catalogReads++
            return ActivityResult.Success(ActivityRoutePage(emptyList(), null))
        }

        override suspend fun get(id: String) = ActivityResult.Failure(ActivityFailure.NotFound)
        override suspend fun save(route: ActivityRoute, expectedRevision: Long?) = error("Unexpected save")
        override suspend fun derive(activityId: String, routeId: String) = error("Unexpected derive")
        override suspend fun delete(id: String) = error("Unexpected delete")
        override suspend fun annotations(packageId: PackageId, bounds: BoundingBox?, after: String?) = error("Unexpected query")
        override suspend fun deleteAnnotation(packageId: PackageId, id: String) = error("Unexpected delete")
    }
}
