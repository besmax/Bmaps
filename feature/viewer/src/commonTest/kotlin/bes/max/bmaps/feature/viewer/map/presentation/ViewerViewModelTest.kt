/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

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

    @Test fun ordinaryViewerRequiresLabOptInAndReviewKeepsItsConfiguredRenderer() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.open(repository.id)
            runCurrent()
            val original = model.renderer
            model.setOfflineMir(!original.usesMir)
            assertSame(original, model.renderer)
            assertNull(model.state.value.offlineMir)
            model.openOfflineViewer(repository.id)
            runCurrent()
            if (bes.max.bmaps.feature.viewer.lab.mirLabEnabled) {
                assertEquals(false, model.state.value.offlineMir)
                assertFalse(model.renderer.usesMir)
            } else {
                model.setOfflineMir(!original.usesMir)
                assertSame(original, model.renderer)
                assertNull(model.state.value.offlineMir)
            }
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun referenceHandoffLimitsZoomAndRejectsAnUnrepresentableMinimum() {
        val pyramid = TilePyramid(ZoomRange(0, 0))
        val layout = androidx.compose.ui.unit.IntSize(256, 256)
        assertEquals(2.0, pyramid.referenceHandoffMax(layout, 1.0))
        val wide = TilePyramid(ZoomRange(22, 22), columns = 4_000_000)
        assertNull(wide.referenceHandoffMax(layout, 1e12))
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

    @Test fun onlyPackageFreeMirReviewUsesTheSynchronizedPin() {
        val point = bes.max.bmaps.core.mapengine.MapPoint(.1, .2)
        for (mir in listOf(false, true)) for (vector in listOf(false, true)) {
            val pin = bes.max.bmaps.feature.viewer.activity.ui.reviewMarker(point, "selected", mir, vector)
            assertEquals(mir && vector, pin.gpu)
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
