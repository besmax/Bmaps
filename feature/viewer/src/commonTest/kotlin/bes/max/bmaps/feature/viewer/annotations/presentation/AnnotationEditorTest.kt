/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.datastore.*
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationGeoJson
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationPage
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.feature.viewer.annotations.ui.icons.parseMarkerSvg
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AnnotationEditorTest {
    @Test fun rendererReplacementRetainsSelectedSavedPinOutsideCoincidentCluster() = runTest {
        withAnnotationOwner { owner ->
            val saved = listOf("selected", "a", "b").map {
                Annotation(it, AnnotationKind.MARKER, listOf(GeographicCoordinate(0.0, 0.0)))
            }
            val model = AnnotationEditorViewModel(MemoryAnnotations().apply { values = saved },
                MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one")); runCurrent()
            model.select("selected")
            val pyramid = TilePyramid(ZoomRange(0, 1))
            val camera = MapCameraSnapshot(1, pyramid, MapViewport(), MapWindow(0.0, 0.0, 1.0, 1.0),
                androidx.compose.ui.unit.IntSize(400, 400), 1.0, 4.0)
            model.cameraChanged(pyramid, camera, 1f)
            model.cameraChanged(pyramid, null, 1f, switchingRenderer = true)
            model.cameraChanged(pyramid, camera.copy(generation = 2), 1f, switchingRenderer = true)
            val state = model.state.value
            assertEquals("selected", state.activeObjectId)
            val groups = AnnotationClusterer(state.catalog, pyramid, setOf(AnnotationKind.MARKER), state.activeObjectId)
                .groups(camera, 1f)
            assertEquals(setOf(listOf("selected"), listOf("a", "b")), groups.map { it.ids }.toSet())
        }
    }

    @Test fun persistedClusteringPreferenceUpdatesOpenViewerWithoutLosingObjects() = runTest {
        withAnnotationOwner { owner ->
            val repository = MemoryAnnotations().apply {
                values = listOf(Annotation("pin", AnnotationKind.MARKER, listOf(GeographicCoordinate(0.0, 0.0))))
            }
            val preferences = MemoryPreferences()
            val model = AnnotationEditorViewModel(repository, preferences, AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one")); runCurrent()
            assertTrue(model.state.value.catalogReady)
            preferences.setDisplayPreferences(ThemePreference.SYSTEM, false, preferences.preferences.value.coordinateFormat, preferences.preferences.value.defaultCoordinateSystem); runCurrent()
            assertFalse(model.state.value.clusteringEnabled)
            assertEquals(1, annotationOverlays(model.state.value, TilePyramid(ZoomRange(0, 0))).markers.size)
            preferences.setDisplayPreferences(ThemePreference.SYSTEM, true, preferences.preferences.value.coordinateFormat, preferences.preferences.value.defaultCoordinateSystem); runCurrent()
            assertTrue(model.state.value.clusteringEnabled)
        }
    }

    @Test fun catalogLimitAndRetryNeverExposeIncompleteCounts() = runTest {
        withAnnotationOwner { owner ->
            val repository = MemoryAnnotations().apply {
                values = (0..1000).map { Annotation("p$it", AnnotationKind.MARKER, listOf(GeographicCoordinate(0.0, 0.0))) }
            }
            val model = AnnotationEditorViewModel(repository, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one")); runCurrent()
            assertFalse(model.state.value.catalogReady)
            assertTrue(model.state.value.catalogTooMany)
            repository.values = repository.values.take(1000)
            model.retry(); runCurrent()
            assertTrue(model.state.value.catalogReady)
            assertEquals(1000, model.state.value.catalog.size)
        }
    }

    @Test fun drawingUndoEditingAndCancelPreserveCommittedGeometry() = runTest {
        withAnnotationOwner { owner ->
            val repository = MemoryAnnotations()
            val model = AnnotationEditorViewModel(repository, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one")); runCurrent()
            model.start(AnnotationKind.POLYGON)
            val a = GeographicCoordinate(0.0, 0.0)
            val b = GeographicCoordinate(0.0, 1.0)
            val c = GeographicCoordinate(1.0, 0.0)
            model.addPoint(a); model.addPoint(b); model.addPoint(c)
            model.undo()
            assertEquals(listOf(a, b), model.state.value.draft?.coordinates)
            model.save()
            assertNotNull(model.state.value.error)
            assertTrue(repository.values.isEmpty())
            model.addPoint(c); model.color("#1E88E5"); model.undo()
            assertEquals("#E53935", model.state.value.draft?.color)
            model.save(); runCurrent()
            val saved = repository.values.single()
            model.select(saved.id); model.edit(); model.replaceVertex(1); model.addPoint(GeographicCoordinate(0.0, 2.0))
            model.undo()
            assertEquals(saved.coordinates, model.state.value.draft?.coordinates)
            model.removeVertex(0); model.cancel()
            assertEquals(saved, repository.values.single())
            assertNull(model.state.value.draft)
        }
    }

    @Test fun failedSaveRetainsDraftAndImportAddsFreshIds() = runTest {
        withAnnotationOwner { owner ->
            val repository = MemoryAnnotations()
            val model = AnnotationEditorViewModel(repository, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one")); runCurrent()
            model.start(AnnotationKind.MARKER); model.addPoint(GeographicCoordinate(1.0, 2.0)); model.color("#43A047")
            repository.fail = true
            model.save(); runCurrent()
            assertEquals("#43A047", model.state.value.draft?.color)
            repository.fail = false
            model.save(); runCurrent()
            val original = repository.values.single()
            model.geoJson(true); model.geoJsonText(AnnotationGeoJson.encode(listOf(original)))
            model.importAnnotations(); model.state.first { !it.busy }; runCurrent()
            assertEquals(2, repository.values.size)
            assertEquals(2, repository.values.map { it.id }.distinct().size)
            model.open(PackageId("two")); runCurrent()
            assertNull(model.state.value.draft)
        }
    }

    @Test fun gpxImportWaitsForConfirmationAndInvalidBatchWritesNothing() = runTest {
        withAnnotationOwner { owner ->
            val repository = MemoryAnnotations()
            val model = AnnotationEditorViewModel(repository, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one")); runCurrent()
            val text = """<gpx version="1.1"><wpt lat="1" lon="2"><name>Camp</name></wpt></gpx>"""
            model.geoJson(true); model.geoJsonText(text)
            assertTrue(repository.values.isEmpty())
            model.importAnnotations(); model.state.first { !it.busy }; runCurrent()
            assertEquals("Camp", repository.values.single().name)
            model.geoJson(true); model.geoJsonText(text)
            model.importAnnotations(); model.state.first { !it.busy }; runCurrent()
            assertEquals(2, repository.values.map { it.id }.distinct().size)
            val before = repository.values
            model.geoJson(true)
            model.geoJsonText(text.replace("</gpx>", """<wpt lat="99" lon="0"/></gpx>"""))
            model.importAnnotations(); model.state.first { !it.busy }; runCurrent()
            assertEquals(before, repository.values)
            assertNotNull(model.state.value.error)
        }
    }

    @Test fun movingDraftVertexInvalidatesOldHeightAndUndoRestoresIt() = runTest {
        withAnnotationOwner { owner ->
            val oldHeight = AnnotationElevation(15.0, "EGM96")
            val marker = Annotation("pin", AnnotationKind.MARKER, listOf(GeographicCoordinate(1.0, 1.0)),
                elevations = listOf(oldHeight))
            val repository = MemoryAnnotations().apply { values = listOf(marker) }
            var sampled = false
            val model = AnnotationEditorViewModel(repository, MemoryPreferences(), AnnotationElevationResolver { _, values ->
                assertNull(values.single().elevations.getOrNull(0))
                sampled = true
                values.map { it.copy(elevations = listOf(AnnotationElevation(27.0, "EGM2008"))) }
            })
            owner.attach(model)
            model.open(PackageId("one")); runCurrent()
            model.select(marker.id); model.edit(); model.replaceVertex(0)
            model.addPoint(GeographicCoordinate(2.0, 2.0))
            assertNull(model.state.value.draft?.elevations?.getOrNull(0))
            model.undo()
            assertEquals(oldHeight, model.state.value.draft?.elevations?.single())
            model.replaceVertex(0); model.addPoint(GeographicCoordinate(2.0, 2.0))
            model.save(); runCurrent()
            assertTrue(sampled)
            assertEquals(27.0, repository.values.single().elevations.single()?.meters)
        }
    }

    @Test fun svgCatalogUsesTintableVectorPaths() {
        val vector = parseMarkerSvg("""<svg viewBox="0 0 24 24"><path d="M0 0L24 0L12 24Z"/></svg>""", "fixture")
        assertEquals(24f, vector.viewportWidth)
        assertEquals(1, vector.root.size)
    }
}

private class MemoryAnnotations : AnnotationRepository {
    var values = emptyList<Annotation>()
    var fail = false
    override suspend fun annotations(packageId: PackageId, bounds: BoundingBox?, after: String?) = PackageResult.Success(AnnotationPage(values, null))
    override suspend fun saveAnnotations(packageId: PackageId, annotations: List<Annotation>): PackageResult<Unit> {
        if (fail) return PackageResult.Failure(PackageFailure.Io)
        values = values.filterNot { old -> annotations.any { it.id == old.id } } + annotations
        return PackageResult.Success(Unit)
    }
    override suspend fun deleteAnnotation(packageId: PackageId, id: String): PackageResult<Unit> {
        values = values.filterNot { it.id == id }
        return PackageResult.Success(Unit)
    }
}

private class MemoryPreferences : UserPreferencesRepository {
    override val preferences = MutableStateFlow(UserPreferences())
    override suspend fun setClusterMapObjects(enabled: Boolean) { preferences.value = preferences.value.copy(clusterMapObjects = enabled) }
    override suspend fun setCoordinateFormat(format: bes.max.bmaps.core.datastore.CoordinateFormat) { preferences.value = preferences.value.copy(coordinateFormat = format) }
    override suspend fun setTheme(theme: ThemePreference) { preferences.value = preferences.value.copy(theme = theme) }
    override suspend fun setDefaultCoordinateSystem(identifier: String) { preferences.value = preferences.value.copy(defaultCoordinateSystem = identifier) }
    override suspend fun setDisplayPreferences(theme: ThemePreference, clusterMapObjects: Boolean, coordinateFormat: bes.max.bmaps.core.datastore.CoordinateFormat, defaultCoordinateSystem: String) {
        preferences.value = preferences.value.copy(theme = theme, clusterMapObjects = clusterMapObjects, coordinateFormat = coordinateFormat, defaultCoordinateSystem = defaultCoordinateSystem)
    }
}
