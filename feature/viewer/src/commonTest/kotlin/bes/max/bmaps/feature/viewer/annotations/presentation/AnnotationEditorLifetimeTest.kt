/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.datastore.*
import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationPage
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AnnotationEditorLifetimeTest {
    private val first = PackageId("first")
    private val second = PackageId("second")
    private val point = GeographicCoordinate(4.0, 5.0)

    @Test
    fun successfulReadDoesNotClearAnImportError() = runTest {
        withAnnotationOwner { owner ->
            val editor = owner.editor(Repository())
            runCurrent()
            editor.geoJson(true)
            editor.geoJsonText("not a document")
            editor.importAnnotations()
            editor.state.first { !it.busy }
            val error = assertNotNull(editor.state.value.error)
            editor.retry()
            runCurrent()
            assertEquals(error, editor.state.value.error)
        }
    }

    @Test
    fun lateViewportAndCatalogResponsesCannotReplaceNewMap() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = object : Repository() {
            override suspend fun annotations(packageId: PackageId, bounds: BoundingBox?, after: String?): PackageResult<AnnotationPage> {
                if (packageId == first) withContext(NonCancellable) { gate.await() }
                return super.annotations(packageId, bounds, after)
            }
        }
        withAnnotationOwner { owner ->
            val editor = owner.editor(repository)
            runCurrent()
            editor.open(second)
            runCurrent()
            val before = editor.state.value
            gate.complete(Unit)
            runCurrent()
            assertEquals(before, editor.state.value)
        }
    }

    @Test
    fun cancelledElevationLookupCannotStartAWrite() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = Repository()
        withAnnotationOwner { owner ->
            val editor = owner.editor(repository, AnnotationElevationResolver { _, values ->
                withContext(NonCancellable) { gate.await() }
                values
            })
            editor.quickMarker(point)
            runCurrent()
            assertTrue(editor.state.value.busy)
            editor.open(second)
            gate.complete(Unit)
            runCurrent()
            assertTrue(repository.writes.isEmpty())
        }
    }

    @Test
    fun returningToSamePackageDoesNotGiveOldSaveOwnershipOfBusyFlag() = runTest {
        val old = CompletableDeferred<Unit>()
        val current = CompletableDeferred<Unit>()
        val repository = object : Repository() {
            override suspend fun saveAnnotations(packageId: PackageId, annotations: List<Annotation>): PackageResult<Unit> {
                val gate = if (writes.isEmpty()) old else current
                writes += annotations.single().id
                withContext(NonCancellable) { gate.await() }
                return PackageResult.Success(Unit)
            }
        }
        withAnnotationOwner { owner ->
            val editor = owner.editor(repository)
            editor.quickMarker(point)
            runCurrent()
            editor.open(second)
            editor.open(first)
            editor.quickMarker(point)
            runCurrent()
            old.complete(Unit)
            runCurrent()
            val busy = editor.state.value.busy
            current.complete(Unit)
            runCurrent()
            assertEquals(2, repository.writes.size)
            assertTrue(busy)
            assertFalse(editor.state.value.busy)
        }
    }

    @Test
    fun failedImportReusesIdsOnlyWhileRetryingSameInput() = runTest {
        val repository = Repository()
        withAnnotationOwner { owner ->
            val editor = owner.editor(repository)
            val text = """<gpx version="1.1"><wpt lat="1" lon="2"/></gpx>"""
            editor.geoJson(true)
            editor.geoJsonText(text)
            repeat(2) {
                editor.importAnnotations()
                editor.state.first { !it.busy }
            }
            editor.geoJson(false)
            editor.geoJson(true)
            editor.geoJsonText(text)
            editor.importAnnotations()
            editor.state.first { !it.busy }
            assertEquals(3, repository.writes.size)
            assertEquals(repository.writes[0], repository.writes[1])
            assertNotEquals(repository.writes[0], repository.writes[2])
        }
    }

    private fun AnnotationTestOwner.editor(
        repository: AnnotationRepository,
        resolver: AnnotationElevationResolver = AnnotationElevationResolver { _, values -> values },
    ) = AnnotationEditorViewModel(repository, Preferences, resolver).also {
        attach(it)
        it.open(first)
    }

    private open class Repository : AnnotationRepository {
        val writes = mutableListOf<String>()

        override suspend fun annotations(packageId: PackageId, bounds: BoundingBox?, after: String?): PackageResult<AnnotationPage> {
            val item = Annotation(
                id = packageId.value,
                kind = AnnotationKind.MARKER,
                coordinates = listOf(GeographicCoordinate(1.0, 2.0))
            )
            return PackageResult.Success(AnnotationPage(listOf(item), null))
        }

        override suspend fun saveAnnotations(packageId: PackageId, annotations: List<Annotation>): PackageResult<Unit> {
            writes += annotations.single().id
            return PackageResult.Failure(PackageFailure.Io)
        }

        override suspend fun deleteAnnotation(packageId: PackageId, id: String) = error("Unexpected deletion")
    }

    private object Preferences : UserPreferencesRepository {
        override val preferences = flowOf(UserPreferences())

        override suspend fun setTheme(theme: ThemePreference) = Unit
        override suspend fun setClusterMapObjects(enabled: Boolean) = Unit
        override suspend fun setCoordinateFormat(format: CoordinateFormat) = Unit
        override suspend fun setDefaultCoordinateSystem(identifier: String) = Unit
        override suspend fun setDisplayPreferences(
            theme: ThemePreference,
            clusterMapObjects: Boolean,
            coordinateFormat: CoordinateFormat,
            defaultCoordinateSystem: String,
        ) = Unit
    }
}
