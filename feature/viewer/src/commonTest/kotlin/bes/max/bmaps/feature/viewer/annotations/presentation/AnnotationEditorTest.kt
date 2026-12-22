/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.camera.MapController

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.mapPosition
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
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
    @Test fun quickMarkersHaveIndependentUndoAndRetainLastStyle() = runTest {
        withAnnotationOwner { owner ->
            val repo = MemoryAnnotations()
            val model = AnnotationEditorViewModel(repo, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one"))
            runCurrent()
            val point = GeographicCoordinate(4.0, 5.0)
            model.start(AnnotationKind.MARKER)
            model.color("#43A047")
            model.placeMarker(point)
            runCurrent()
            val first = repo.values.single()
            assertEquals(listOf(point), first.coordinates)
            assertEquals(first.id, model.state.value.undoMarkerId)
            model.quickMarker(point)
            runCurrent()
            val second = repo.values.last()
            assertNotEquals(first.id, second.id)
            assertEquals(first.color, second.color)
            model.undoMarker(first.id)
            runCurrent()
            assertEquals(2, repo.values.size)
            model.undoMarker(second.id)
            runCurrent()
            assertEquals(listOf(first), repo.values)
            assertNull(model.state.value.undoMarkerId)
        }
    }

    @Test fun failedQuickPlacementKeepsExactPointAndNeverOffersDeletion() = runTest {
        withAnnotationOwner { owner ->
            val repo = MemoryAnnotations().apply { fail = true }
            val model = AnnotationEditorViewModel(repo, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one"))
            runCurrent()
            val point = GeographicCoordinate(2.0, 3.0)
            model.quickMarker(point)
            runCurrent()
            assertEquals(listOf(point), model.state.value.draft?.coordinates)
            assertNull(model.state.value.undoMarkerId)
            assertTrue(repo.values.isEmpty())
            model.cancel()
            model.quickMarker(GeographicCoordinate(Double.NaN, 30.0))
            runCurrent()
            assertNull(model.state.value.draft)
        }
    }

    @Test fun centerDrawingIgnoresTapsAndEditingAfterUndoDropsRedo() = runTest {
        withAnnotationOwner { owner ->
            val model = AnnotationEditorViewModel(MemoryAnnotations(), MemoryPreferences(), AnnotationElevationResolver { _, v -> v })
            owner.attach(model)
            model.open(PackageId("one"))
            model.start(AnnotationKind.LINE)
            model.centerMode(true)
            model.mapEvent(world, MapEvent.Tap(MapPoint(0.5, 0.5)))
            model.select("other", MapPoint(0.25, 0.25))
            assertTrue(model.state.value.draft!!.coordinates.isEmpty())
            val a = GeographicCoordinate(1.0, 2.0)
            val b = GeographicCoordinate(2.0, 3.0)
            model.addPoint(a)
            model.addPoint(b)
            model.undo()
            model.redo()
            assertEquals(listOf(a, b), model.state.value.draft?.coordinates)
            model.undo()
            model.addPoint(GeographicCoordinate(5.0, 6.0))
            assertTrue(model.state.value.redoHistory.isEmpty())
            model.cancel()
            model.start(AnnotationKind.LINE)
            assertFalse(model.state.value.centerMode)
        }
    }

    @Test fun chooserKeepsPressedLocationAndUsesCenterOnlyForUnanchoredMarkers() = runTest {
        withAnnotationOwner { owner ->
            val repo = MemoryAnnotations()
            val model = AnnotationEditorViewModel(repo, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one"))
            val point = GeographicCoordinate(1.0, 3.0)
            model.chooseObject(point)
            model.create(AnnotationKind.LINE)
            assertEquals(listOf(point), model.state.value.draft?.coordinates)
            assertFalse(model.state.value.choosing)
            model.requestDiscard()
            assertTrue(model.state.value.discardRequested)
            model.requestDiscard(false)
            assertNotNull(model.state.value.draft)
            model.cancel()
            model.chooseObject()
            model.create(AnnotationKind.MARKER)
            assertTrue(model.state.value.centerMode)
            assertTrue(repo.values.isEmpty())
            model.cancel()
            model.chooseObject(point)
            model.create(AnnotationKind.MARKER)
            runCurrent()
            assertEquals(listOf(point), repo.values.single().coordinates)
        }
    }

    @Test fun typedPointIsAuthoritativeUntilNextPanAndSurvivesPropertyEditing() = runTest {
        withAnnotationOwner { owner ->
            val repo = MemoryAnnotations()
            val model = AnnotationEditorViewModel(repo, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one"))
            model.chooseObject()
            model.create(AnnotationKind.MARKER)
            val typed = GeographicCoordinate(1.23456789012, 4.56789012345)
            model.manualPoint(typed)
            assertEquals(typed, model.state.value.enteredPoint)
            model.manualPoint(null)
            assertNull(model.state.value.enteredPoint)
            model.manualPoint(typed)
            model.markerProperties(typed)
            assertEquals(listOf(typed), model.state.value.draft?.coordinates)
            model.name("Manual")
            model.save()
            runCurrent()
            assertEquals(listOf(typed), repo.values.single().coordinates)
            assertNull(model.state.value.enteredPoint)
        }
    }

    @Test fun repeatUsesFreshIdAndDoesNotLetOldUndoDiscardCurrentWork() = runTest {
        withAnnotationOwner { owner ->
            val repo = MemoryAnnotations()
            val model = AnnotationEditorViewModel(repo, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one"))
            model.quickMarker(GeographicCoordinate(5.0, 6.0))
            runCurrent()
            val first = repo.values.single()
            model.repeatMarker(first.id)
            assertTrue(model.state.value.centerMode)
            val draft = assertNotNull(model.state.value.draft)
            assertNotEquals(first.id, draft.id)
            model.undoMarker(first.id)
            runCurrent()
            assertEquals(listOf(first), repo.values)
            assertEquals(draft, model.state.value.draft)
            model.placeMarker(GeographicCoordinate(7.0, 8.0))
            runCurrent()
            assertEquals(2, repo.values.size)
        }
    }

    @Test fun failedUndoExpiresAndCannotDeleteTheMarkerLater() = runTest {
        withAnnotationOwner { owner ->
            val repo = MemoryAnnotations()
            val model = AnnotationEditorViewModel(repo, MemoryPreferences(), AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one"))
            model.quickMarker(GeographicCoordinate(3.0, 4.0))
            runCurrent()
            val id = repo.values.single().id
            repo.fail = true
            model.undoMarker(id)
            runCurrent()
            assertNull(model.state.value.undoMarkerId)
            repo.fail = false
            model.undoMarker(id)
            runCurrent()
            assertEquals(id, repo.values.single().id)
        }
    }

    @Test fun rotationSettingRecoversFromTransientReadFailure() = runTest {
        withAnnotationOwner { owner ->
            var attempts = 0
            val store = object : UserPreferencesRepository by MemoryPreferences() {
                override val preferences = kotlinx.coroutines.flow.flow {
                    if (attempts++ == 0) error("read interrupted")
                    emit(UserPreferences(offlineMapRotation = true))
                }
            }
            val model = bes.max.bmaps.feature.viewer.map.presentation.ViewerRotationViewModel(store)
            owner.attach(model)
            runCurrent()
            assertEquals(false, model.enabled.value)
            advanceTimeBy(1100)
            runCurrent()
            assertEquals(true, model.enabled.value)
        }
    }

    private val world = TilePyramid(ZoomRange(0, 1))
    private val camera = MapCameraSnapshot(1, world, MapViewport(), MapWindow(0.0, 0.25, 1.0, 0.75),
        IntSize(400, 200), 1.0, 4.0)

    @Test fun rendererAndDraftChangesRetireOldVertexHitsWithoutResettingUndo() = runTest {
        withAnnotationOwner { owner ->
            val model = AnnotationEditorViewModel(MemoryAnnotations(), MemoryPreferences(),
                AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one"))
            runCurrent()
            model.cameraChanged(world, camera, 1f)
            model.start(AnnotationKind.POLYGON)
            model.addPoint(GeographicCoordinate(0.0, 0.0))
            model.addPoint(GeographicCoordinate(0.0, 1.0))
            fun vertex() = annotationOverlays(model.state.value, world).targets.getValue("draft-vertex:0")
            val retired = vertex()
            model.replaceVertex(1)
            val before = model.state.value
            val controller = MapController()
            val hit = MapPoint(0.5, 0.5)
            model.cameraChanged(world, null, 1f, switchingRenderer = true)
            model.clickOverlay(retired, hit, controller)
            model.clickOverlay(vertex(), hit, controller)
            model.mapEvent(world, MapEvent.Tap(hit))
            assertEquals(before.draft, model.state.value.draft)
            assertEquals(1, model.state.value.replacingVertex)
            model.cameraChanged(world, camera.copy(viewport = MapViewport(rotation = 90.0)), 1f, switchingRenderer = true)
            model.clickOverlay(retired, hit, controller)
            assertEquals(1, model.state.value.replacingVertex)
            assertEquals(before.history, model.state.value.history)
            model.mapEvent(TilePyramid(ZoomRange(0, 0)), MapEvent.Tap(hit))
            assertEquals(before.draft, model.state.value.draft)
            val prior = vertex()
            val destination = MapPoint(0.6, 0.5)
            model.mapEvent(world, MapEvent.Tap(destination))
            assertEquals(world.coordinateAt(destination), model.state.value.draft?.coordinates?.last())
            model.clickOverlay(prior, hit, controller)
            assertNull(model.state.value.replacingVertex)
            model.clickOverlay(vertex(), hit, controller)
            assertEquals(0, model.state.value.replacingVertex)
            model.undo()
            model.clickOverlay(prior, hit, controller)
            assertNull(model.state.value.replacingVertex)
            assertEquals(before.draft, model.state.value.draft)
            assertEquals(before.history, model.state.value.history)
        }
    }

    @Test fun draftHandlesShareTheExactPathProjectionAtHighZoom() {
        val origin = 1L shl 51
        val region = TilePyramid(ZoomRange(52, 52), origin, origin)
        val step = 360.0 / (1L shl 52)
        val draft = Annotation("draft", AnnotationKind.LINE, listOf(
            GeographicCoordinate(-step / 32, step / 32),
            GeographicCoordinate(-step / 8, step / 8),
        ))
        val overlays = annotationOverlays(AnnotationEditorState(draft = draft), region)
        assertEquals(overlays.paths.single().points, overlays.markers.map { it.position })
    }

    @Test fun rotatedPathHitUsesCurrentPyramidBeforeFirstViewportEventAndRejectsRetiredGeneration() = runTest {
        withAnnotationOwner { owner ->
            val line = Annotation("line", AnnotationKind.LINE,
                listOf(GeographicCoordinate(0.0, 0.0), GeographicCoordinate(0.0, 90.0)))
            val repository = MemoryAnnotations().apply { values = listOf(line) }
            val model = AnnotationEditorViewModel(repository, MemoryPreferences(),
                AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one"))
            runCurrent()
            model.cameraChanged(world, camera, 1f)
            fun target() = annotationOverlays(model.state.value, world).targets.getValue(objectOverlayId(line.id))
            val old = target()
            val rotated = camera.copy(generation = 2, viewport = MapViewport(rotation = 90.0))
            model.cameraChanged(world, rotated, 1f)
            val point = assertNotNull(rotated.mapPosition(Offset(200f, 150f)))
            assertEquals(MapPoint(0.625, 0.5), point)
            val controller = MapController()
            model.clickOverlay(old, point, controller)
            assertNull(model.state.value.activeObject)
            model.clickOverlay(target(), point, controller)
            assertEquals(world.coordinateAt(point), model.state.value.activeObjectUi?.calloutCoordinate)
            assertEquals(Offset(200f, 150f), rotated.calloutAnchor(point))
            assertEquals(Offset(250f, 100f), camera.calloutAnchor(point))
        }
    }

    @Test fun rotatedViewportQueriesTheCornersOutsideTheUnrotatedWindow() = runTest {
        withAnnotationOwner { owner ->
            val repository = MemoryAnnotations()
            val model = AnnotationEditorViewModel(repository, MemoryPreferences(),
                AnnotationElevationResolver { _, values -> values })
            owner.attach(model)
            model.open(PackageId("one"))
            runCurrent()
            val rotated = camera.copy(viewport = MapViewport(rotation = 90.0))
            model.cameraChanged(world, rotated, 1f)
            model.mapEvent(world, MapEvent.ViewportChanged(rotated.viewport, rotated.visibleWindow))
            advanceTimeBy(181)
            val bounds = assertNotNull(repository.lastBounds)
            assertEquals(-90.0, bounds.west, 1e-6)
            assertEquals(90.0, bounds.east, 1e-6)
            assertEquals(WebMercator.MAX_LATITUDE, bounds.north, 1e-6)
        }
    }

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
                IntSize(400, 400), 1.0, 4.0)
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
    var lastBounds: BoundingBox? = null
    override suspend fun annotations(packageId: PackageId, bounds: BoundingBox?, after: String?): PackageResult<AnnotationPage> {
        lastBounds = bounds
        return PackageResult.Success(AnnotationPage(values, null))
    }
    override suspend fun saveAnnotations(packageId: PackageId, annotations: List<Annotation>): PackageResult<Unit> {
        if (fail) return PackageResult.Failure(PackageFailure.Io)
        values = values.filterNot { old -> annotations.any { it.id == old.id } } + annotations
        return PackageResult.Success(Unit)
    }
    override suspend fun deleteAnnotation(packageId: PackageId, id: String): PackageResult<Unit> {
        if (fail) return PackageResult.Failure(PackageFailure.Io)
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
