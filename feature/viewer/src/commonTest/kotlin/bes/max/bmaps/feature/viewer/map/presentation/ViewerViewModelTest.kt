/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.integration.MapRendererEvent

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.LayerId
import bes.max.bmaps.domain.mapbuilder.model.MapAvatar
import bes.max.bmaps.domain.mapbuilder.model.PackageAsset
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageLayer
import bes.max.bmaps.domain.mapbuilder.model.PackageManifest
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.model.PackageState
import bes.max.bmaps.domain.mapbuilder.model.PackageSummary
import bes.max.bmaps.domain.mapbuilder.repository.LayerPresentation
import bes.max.bmaps.domain.mapbuilder.repository.OpenedPackage
import bes.max.bmaps.domain.mapbuilder.repository.PackagePage
import bes.max.bmaps.domain.mapbuilder.repository.PackageQuery
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bes.max.bmaps.domain.mapbuilder.repository.PackageVerificationProgress
import bmaps.feature.viewer.generated.resources.*
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ViewerViewModelTest {
    @Test fun rotatedNavigationKeepsTheFollowZoneAndCourseInScreenSpace() {
        val camera = MapCameraSnapshot(
            1, TilePyramid(ZoomRange(0, 10)), MapViewport(MapPoint(.5, .5), 2.0, 90.0),
            MapWindow(.25, .375, .75, .625), androidx.compose.ui.unit.IntSize(800, 400), 1.0, 10.0,
        )
        val fitted = camera.fitRoute(listOf(MapPoint(.3, .5), MapPoint(.7, .5)))
        assertEquals(90.0, fitted.rotation)
        assertEquals(1.0, fitted.scale, 1e-8)
        assertEquals(camera.viewport.center, fitted.center)
        assertNull(camera.followCenter(MapPoint(.5, .58), false))
        val center = assertNotNull(camera.followCenter(MapPoint(.6, .5), false))
        assertEquals(.62, center.x, 1e-8)
        assertEquals(.5, center.y, 1e-8)
        assertEquals(110f, camera.screenCourse(20f))
        assertNull(camera.screenCourse(null))
        val north = camera.copy(viewport = camera.viewport.copy(rotation = 0.0))
        assertEquals(MapPoint(.5, .52), north.followCenter(MapPoint(.5, .5), true))
    }

    @Test fun northResetTakesTheShortestArcAndEndsExactlyAtNorth() {
        assertEquals(-10.0, northRotation(340.0, 0.5))
        assertEquals(10.0, northRotation(20.0, 0.5))
        assertEquals(-10.0, northRotation(-20.0, 0.5))
        assertEquals(0.0, northRotation(359.0, 1.0))
        assertEquals(0.0, northRotation(0.0, 0.5))
    }

    private fun ViewerViewModel.failRenderer() {
        handleEvent(renderer, MapRendererEvent(generation, MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)))
    }

    @Test fun offlineRestartsKeepPackageRegionDraftAndPoseUntilManualRetry() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val layer = repository.manifest.layers.single().copy(
                bounds = BoundingBox(179.0, -1.0, -179.0, 1.0), zoomRange = ZoomRange(8, 12), zoomLevels = setOf(8, 12))
            repository.manifest = repository.manifest.copy(layers = listOf(layer))
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.open(repository.id)
            runCurrent()
            assertEquals(MapCameraBounds.CenterInside, model.rendererConfig?.interactions?.cameraBounds)
            assertEquals(true, model.rendererConfig?.interactions?.elasticOverscroll)
            assertEquals(false, model.rendererConfig?.interactions?.rotation)
            assertEquals(setOf(8, 12), model.rendererConfig?.availableLevels)
            model.selectRegion(1)
            model.selectLevel(12)
            model.showLayers()
            model.layerAppearance(layer.id, true, .35)
            model.previewLayers()
            model.toggleImmersive()
            val before = model.state.value
            val pose = MapViewport(MapPoint(.31, .49), 16.0, 73.0)
            model.handleEvent(model.renderer, MapRendererEvent(model.generation, MapEvent.ViewportChanged(pose)))

            repeat(2) {
                val retired = model.renderer
                val oldGeneration = model.generation
                model.failRenderer()
                runCurrent()
                assertNotSame(retired, model.renderer)
                assertEquals(oldGeneration + 1, model.generation)
                assertEquals(before, model.state.value)
                assertEquals(pose, model.rendererConfig?.initialViewport)
                assertEquals(false, assertNotNull(model.rendererConfig).interactions.rotation)
                assertTrue(assertNotNull(model.rendererConfig).interactions.zoom && assertNotNull(model.rendererConfig).interactions.pan)
                model.handleEvent(retired, MapRendererEvent(model.generation, MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)))
                model.handleEvent(model.renderer, MapRendererEvent(oldGeneration, MapEvent.ViewportChanged(MapViewport())))
                assertEquals(oldGeneration + 1, model.generation)
            }

            val exhausted = model.renderer
            model.failRenderer()
            runCurrent()
            assertEquals(Res.string.viewer_render_error, model.state.value.error)
            assertFalse(model.state.value.loading)
            assertTrue(model.state.value.immersive)
            assertEquals(before.layerDraft, model.state.value.layerDraft)
            val stopped = model.generation
            model.failRenderer()
            model.open(repository.id)
            assertSame(exhausted, model.renderer)
            assertEquals(stopped, model.generation)
            model.retry()
            runCurrent()
            assertNotSame(exhausted, model.renderer)
            assertEquals(before, model.state.value)
            assertEquals(pose, model.rendererConfig?.initialViewport)
            model.failRenderer()
            runCurrent()
            assertNull(model.state.value.error)
            assertEquals(listOf("open"), repository.operations)
            owner.clear()
            runCurrent()
            assertEquals(listOf("open", "close"), repository.operations)
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun tileProgressCannotResetRecoveryBudgetAndRetiredWarningsCannotReplaceError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.open(repository.id)
            runCurrent()
            val key = TileKey(0, 0, 0)
            repeat(3) {
                val renderer = model.renderer
                val generation = model.generation
                model.handleEvent(renderer, MapRendererEvent(generation, MapEvent.TileLoaded("base", key)))
                assertFalse(model.state.value.loading)
                model.failRenderer()
                runCurrent()
                model.handleEvent(renderer, MapRendererEvent(generation, MapEvent.TileMissing("base", key)))
                assertNull(model.state.value.tileWarning)
            }
            assertEquals(Res.string.viewer_render_error, model.state.value.error)
            assertEquals(listOf("open"), repository.operations)
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun packageFreeReviewRestoresRotationWithoutSourcesAndDropsQueuedRetiredTaps() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.openActivityMap()
            assertEquals(MapCameraBounds.ViewportInside, model.rendererConfig?.interactions?.cameraBounds)
            assertEquals(false, model.rendererConfig?.interactions?.elasticOverscroll)
            assertEquals(false, model.rendererConfig?.interactions?.rotation)
            runCurrent()
            val pose = MapViewport(MapPoint(.3, .7), 12_345.0, 315.0)
            model.handleEvent(model.renderer, MapRendererEvent(model.generation, MapEvent.ViewportChanged(pose)))
            model.handleEvent(model.renderer, MapRendererEvent(model.generation, MapEvent.Tap(MapPoint(.1, .2))))
            repeat(2) {
                model.failRenderer()
                runCurrent()
                assertTrue(model.state.value.vectorOnly)
                assertEquals(pose, model.rendererConfig?.initialViewport)
                assertFalse(model.state.value.loading)
            }
            val fresh = MapEvent.Tap(MapPoint(.4, .5))
            model.handleEvent(model.renderer, MapRendererEvent(model.generation, fresh))
            assertEquals(fresh, model.annotationEvents.first().second)
            model.failRenderer()
            assertEquals(Res.string.viewer_render_error, model.state.value.error)
            model.retry()
            runCurrent()
            assertNull(model.state.value.error)
            assertEquals(pose, model.rendererConfig?.initialViewport)
            assertTrue(repository.operations.isEmpty())
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun rendererPosePreservesGeographicCenterAndPixelsAcrossDifferentFitAxes() {
        val old = TilePyramid(ZoomRange(2, 4), 0, 0, 4, 2)
        val next = TilePyramid(ZoomRange(3, 3), 1, 0, 3, 4)
        val layout = androidx.compose.ui.unit.IntSize(400, 320)
        val snapshot = MapCameraSnapshot(1, old, MapViewport(MapPoint(.375, .5), 4.0),
            MapWindow(.25, .25, .5, .75), layout, 400.0 / 4096, 32.0)
        val retained = next.offlineRendererViewport(snapshot, 1.0)
        assertEquals(MapPoint(2.0 / 3, .5), retained.center)
        val fittedTile = minOf(400.0 / next.columns, 320.0 / next.rows)
        assertEquals(4.0 * 400 / 4 * 4, retained.scale * fittedTile * 8, 1e-8)
    }

    @Test fun onlyPackageFreeReviewUsesTheSynchronizedPin() {
        val point = bes.max.bmaps.core.mapengine.MapPoint(.1, .2)
        for (vector in listOf(false, true)) {
            val pin = bes.max.bmaps.feature.viewer.activity.ui.reviewMarker(point, "selected", vector)
            assertEquals(vector, pin.gpu)
            assertEquals(point, pin.position)
            assertEquals("review:selected", pin.id)
            assertEquals("selected", pin.label)
        }
    }

    @Test fun activityOnlyMapNeedsNoPackageOrRasterSource() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.openActivityMap()
            runCurrent()
            assertTrue(model.state.value.vectorOnly)
            assertFalse(model.state.value.loading)
            assertNull(model.state.value.manifest)
            assertNotNull(model.state.value.annotationPyramid)
            assertTrue(repository.operations.isEmpty())
            assertEquals(0, repository.tileOpens)
            model.retry()
            runCurrent()
            assertTrue(repository.operations.isEmpty())
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun recreationReusesSessionAndRetryClosesBeforeOpeningReplacement() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.open(repository.id)
            runCurrent()
            model.open(repository.id)
            runCurrent()
            assertEquals(listOf("open"), repository.operations)
            assertEquals(0, repository.tileOpens)
            model.retry()
            runCurrent()
            assertEquals(listOf("open", "close", "open"), repository.operations)
            owner.clear()
            runCurrent()
            assertEquals(listOf("open", "close", "open", "close"), repository.operations)
        } finally { owner.clear(); Dispatchers.resetMain() }
    }

    @Test fun layerEditsSaveAndCancelWithoutChangingTileAssetIdentity() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val base = repository.manifest.layers.single()
            val overlay = base.copy(id = LayerId("satellite"), tiles = PackageAsset("layers/satellite.mbtiles", 100), renderOrder = 1)
            repository.manifest = repository.manifest.copy(layers = listOf(base, overlay))
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.open(repository.id)
            runCurrent()
            model.showLayers()
            model.layerAppearance(base.id, false, 0.25)
            model.moveLayer(overlay.id, -1)
            model.saveLayers()
            runCurrent()
            assertFalse(model.state.value.layersVisible)
            assertEquals("map_data.mbtiles", repository.manifest.layers.first().tiles.relativePath)
            model.retry()
            runCurrent()
            model.showLayers()
            assertEquals(overlay.id, model.state.value.layerDraft.first().id)
            assertFalse(model.state.value.layerDraft.last().visible)
            assertEquals(0.25, model.state.value.layerDraft.last().opacity)
            model.layerAppearance(base.id, true, 1.0)
            model.dismissLayers()
            model.showLayers()
            assertFalse(model.state.value.layerDraft.last().visible)
            assertEquals(0.25, model.state.value.layerDraft.last().opacity)
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun missingPackageIsRetryableAndPreferencesAreObserved() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository().apply { missing = true }
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.open(repository.id)
            runCurrent()
            assertFalse(model.state.value.loading)
            assertEquals(Res.string.viewer_not_found, model.state.value.error)
            repository.missing = false
            model.retry()
            runCurrent()
            assertNull(model.state.value.error)
            model.favourite()
            runCurrent()
            assertTrue(assertNotNull(model.state.value.summary).favourite)
            model.avatar(MapAvatar.FOREST)
            runCurrent()
            assertEquals("forest", model.state.value.summary?.avatarKey)
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }
}

internal class LocalOnlyRepository : PackageRepository {
    val id = PackageId("local-map")
    private val bounds = BoundingBox(-10.0, -10.0, 10.0, 10.0)
    private val summary = MutableStateFlow(PackageSummary(id, "Local map", bounds, PackageState.READY, 100, 0))
    var manifest = PackageManifest(1, id, "Local map", bounds, ZoomRange(0, 1), 0, 0,
        listOf(PackageLayer(LayerId("base"), "Base", null, PackageAsset("map_data.mbtiles", 100), bounds, ZoomRange(0, 1))))
    val operations = mutableListOf<String>()
    var tileOpens = 0
    var missing = false

    override fun observe(query: PackageQuery): Flow<PackageResult<PackagePage>> =
        summary.map { PackageResult.Success(PackagePage(listOf(it), null)) }
    override fun observe(id: PackageId): Flow<PackageResult<PackageSummary>> = summary.map { PackageResult.Success(it) }
    override suspend fun verifyFully(id: PackageId, onProgress: suspend (PackageVerificationProgress) -> Unit): PackageResult<Unit> =
        PackageResult.Success(Unit)
    override suspend fun open(id: PackageId): PackageResult<OpenedPackage> {
        if (missing) return PackageResult.Failure(PackageFailure.NotFound)
        operations += "open"
        return PackageResult.Success(object : OpenedPackage {
            override val manifest = this@LocalOnlyRepository.manifest
            override suspend fun openTiles(layerId: LayerId): PackageResult<TileSource> {
                tileOpens++
                return PackageResult.Failure(PackageFailure.NotFound)
            }
            override suspend fun close() { operations += "close" }
        })
    }
    override suspend fun delete(id: PackageId): PackageResult<Unit> = PackageResult.Success(Unit)
    override suspend fun setLayerPresentation(id: PackageId, layers: List<LayerPresentation>): PackageResult<Unit> {
        manifest = manifest.copy(layers = manifest.layers.map { layer ->
            val setting = layers.single { it.id == layer.id }
            layer.copy(visible = setting.visible, opacity = setting.opacity, renderOrder = setting.order)
        })
        return PackageResult.Success(Unit)
    }
    override suspend fun setFavourite(id: PackageId, favourite: Boolean): PackageResult<Unit> {
        summary.update { it.copy(favourite = favourite) }
        return PackageResult.Success(Unit)
    }
    override suspend fun setAvatar(id: PackageId, avatar: MapAvatar): PackageResult<Unit> {
        summary.update { it.copy(avatarKey = avatar.storageKey) }
        return PackageResult.Success(Unit)
    }
}
