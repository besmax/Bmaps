/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.core.mapengine.MapEvent
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.RasterRendererEvent
import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.core.mapengine.WebMercator
import bes.max.bmaps.core.mapengine.ZoomRange
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineRendererSwitchTest {
    @Test fun delayedTapDeliveryDropsRetiredRenderersAndGenerations() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.openOfflineViewer(repository.id)
            runCurrent()
            model.setOfflineMir(true)
            fun tap(x: Double) = model.handleEvent(model.renderer,
                RasterRendererEvent(model.generation, MapEvent.Tap(MapPoint(x, .5))))
            tap(.1)
            model.offlineRendererFailed(model.renderer)
            tap(.2)
            model.selectLevel(1)
            tap(.3)
            val delivered = model.annotationEvents.map { it.second }.filterIsInstance<MapEvent.Tap>().first()
            assertEquals(MapPoint(.3, .5), delivered.position)
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun sparseAutomaticHandoffUsesTheLevelThatPreservesZoom() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            for (fallback in listOf(false, true)) {
                val repository = LocalOnlyRepository()
                val world = BoundingBox(-180.0, -WebMercator.MAX_LATITUDE, 180.0, WebMercator.MAX_LATITUDE)
                val layer = repository.manifest.layers.single().copy(bounds = world, zoomRange = ZoomRange(0, 8),
                    zoomLevels = setOf(0, 8))
                repository.manifest = repository.manifest.copy(layers = listOf(layer))
                val model = ViewerViewModel(repository)
                owner.put("viewer", model)
                model.openOfflineViewer(repository.id)
                runCurrent()
                model.mapLayoutChanged(IntSize(256, 256))
                model.setOfflineMir(true)
                model.selectLevel(8) // The explicit world pyramid requires a scale of at least 32.
                model.selectLevel(null)
                assertNull(model.state.value.selectedLevel)
                if (fallback) model.offlineRendererFailed(model.renderer) else model.setOfflineMir(false)
                assertFalse(model.renderer.usesMir)
                assertEquals(8, model.state.value.selectedLevel)
                assertEquals(listOf("open"), repository.operations)
            }
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun changingTrackRoleKeepsTheOpenPackageOptInAndDraft() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.openOfflineViewer(repository.id)
            runCurrent()
            model.setOfflineMir(true)
            model.selectLevel(1)
            model.showLayers()
            model.layerAppearance(repository.manifest.layers.first().id, false, .25)
            val before = model.state.value
            val renderer = model.renderer
            model.open(repository.id)
            runCurrent()
            model.openOfflineViewer(repository.id)
            runCurrent()
            assertSame(renderer, model.renderer)
            assertEquals(before, model.state.value)
            assertEquals(listOf("open"), repository.operations)
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun preCameraFailureAfterLevelChangeUsesLayoutAndFallsBackToAutomatic() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val bounds = BoundingBox(-180.0, -WebMercator.MAX_LATITUDE, 180.0, WebMercator.MAX_LATITUDE)
            repository.manifest = repository.manifest.copy(layers = listOf(repository.manifest.layers.single().copy(
                bounds = bounds, zoomRange = ZoomRange(0, 22))))
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.openOfflineViewer(repository.id)
            runCurrent()
            model.mapLayoutChanged(IntSize(4096, 4096))
            model.setOfflineMir(true)
            model.selectLevel(22)
            assertEquals(22, model.state.value.selectedLevel)
            assertNull(model.renderer.camera.value)
            model.offlineRendererFailed(model.renderer)
            assertFalse(model.renderer.usesMir)
            assertNull(model.state.value.selectedLevel)
            assertEquals(ZoomRange(0, 22), model.state.value.annotationPyramid?.levels)
            assertNull(model.state.value.error)
            assertEquals(listOf("open"), repository.operations)
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun switchesAndFallsBackWithinOnePackageAndRejectsLateFailure() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.openOfflineViewer(repository.id)
            runCurrent()
            model.selectLevel(1)
            model.showLayers()
            model.showDetails(true)
            val state = model.state.value
            model.setOfflineMir(true)
            val first = model.renderer
            assertTrue(first.usesMir)
            model.setOfflineMir(false)
            model.setOfflineMir(true)
            val replacement = model.renderer
            model.offlineRendererFailed(first)
            assertSame(replacement, model.renderer)
            model.offlineRendererFailed(replacement)
            runCurrent()
            assertFalse(model.renderer.usesMir)
            assertEquals(false, model.state.value.offlineMir)
            assertEquals(state.selectedLevel, model.state.value.selectedLevel)
            assertEquals(state.region, model.state.value.region)
            assertEquals(state.layerDraft, model.state.value.layerDraft)
            assertTrue(model.state.value.layersVisible && model.state.value.details)
            assertSame(state.manifest, model.state.value.manifest)
            assertNull(model.state.value.error)
            assertEquals(listOf("open"), repository.operations)
            owner.clear()
            runCurrent()
            assertEquals(listOf("open", "close"), repository.operations)
        } finally { owner.clear(); runCurrent(); Dispatchers.resetMain() }
    }
}
