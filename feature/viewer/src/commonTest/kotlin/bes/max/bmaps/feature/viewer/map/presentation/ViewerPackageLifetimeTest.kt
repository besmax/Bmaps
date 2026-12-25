/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.core.mapengine.MapEvent
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.core.mapengine.integration.MapRendererEvent
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.repository.LayerPresentation
import bes.max.bmaps.domain.mapbuilder.repository.OpenedPackage
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class ViewerPackageLifetimeTest {
    @Test
    fun consecutiveRetriesWaitForTheOriginalClose() = withViewer { model, repository ->
        model.retry()
        model.retry()
        runCurrent()
        assertTrue(repository.closing.isCompleted)
        assertEquals(listOf("open"), repository.local.operations)
        repository.releaseClose.complete(Unit)
        runCurrent()
        assertEquals(listOf("open", "close", "open"), repository.local.operations)
    }

    @Test
    fun lateLayerSaveCannotReplaceAnotherMapsDraft() = withViewer { model, repository ->
        model.showLayers()
        model.layerAppearance(repository.local.manifest.layers.first().id, false, 0.2)
        model.saveLayers()
        runCurrent()
        assertTrue(model.state.value.busy)
        val next = PackageId("other")
        repository.local.manifest = repository.local.manifest.copy(id = next)
        repository.releaseClose.complete(Unit)
        model.open(next)
        runCurrent()
        model.showLayers()
        val before = model.state.value
        repository.releaseSave.complete(Unit)
        runCurrent()
        assertEquals(before, model.state.value)
    }

    @Test
    fun cancelledOpenClosesItsHandleWithoutReplacingTheActivityScene() = withViewer { model, repository ->
        repository.releaseClose.complete(Unit)
        repository.holdOpen = true
        model.retry()
        runCurrent()
        assertTrue(repository.opening.isCompleted)
        model.openActivityMap()
        runCurrent()
        repository.releaseOpen.complete(Unit)
        runCurrent()
        assertTrue(model.state.value.vectorOnly)
        assertNull(model.state.value.manifest)
        assertEquals(listOf("open", "close", "open", "close"), repository.local.operations)
    }

    @Test
    fun changingRegionDuringReopenFitsTheNewHalf() = withViewer { model, repository ->
        val manifest = repository.local.manifest
        val layer = manifest.layers.single().copy(
            bounds = BoundingBox(179.0, -1.0, -179.0, 1.0),
            zoomRange = ZoomRange(8, 12)
        )
        repository.local.manifest = manifest.copy(layers = listOf(layer))
        repository.releaseClose.complete(Unit)
        model.retry()
        runCurrent()
        val pose = MapViewport(MapPoint(0.31, 0.49), 16.0, 73.0)
        model.handleEvent(model.renderer, MapRendererEvent(model.generation, MapEvent.ViewportChanged(pose)))
        model.retry()
        model.selectRegion(1)
        runCurrent()
        val pyramid = requireNotNull(model.state.value.annotationPyramid)
        assertEquals(offlineInitialViewport(layer, 1, pyramid, 1.0), model.rendererConfig?.initialViewport)
    }

    private fun withViewer(block: TestScope.(ViewerViewModel, DelayedRepository) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        val repository = DelayedRepository()
        try {
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.open(repository.local.id)
            runCurrent()
            block(model, repository)
        } finally {
            repository.releaseClose.complete(Unit)
            repository.releaseOpen.complete(Unit)
            repository.releaseSave.complete(Unit)
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private class DelayedRepository(
        val local: LocalOnlyRepository = LocalOnlyRepository(),
    ) : PackageRepository by local {
        val closing = CompletableDeferred<Unit>()
        val opening = CompletableDeferred<Unit>()
        val releaseClose = CompletableDeferred<Unit>()
        val releaseOpen = CompletableDeferred<Unit>()
        val releaseSave = CompletableDeferred<Unit>()
        var holdOpen = false

        override suspend fun open(id: PackageId): PackageResult<OpenedPackage> {
            val handle = (local.open(id) as PackageResult.Success).value
            if (holdOpen) {
                opening.complete(Unit)
                withContext(NonCancellable) { releaseOpen.await() }
            }
            return PackageResult.Success(object : OpenedPackage by handle {
                override suspend fun close() {
                    closing.complete(Unit)
                    releaseClose.await()
                    handle.close()
                }
            })
        }

        override suspend fun setLayerPresentation(id: PackageId, layers: List<LayerPresentation>): PackageResult<Unit> {
            withContext(NonCancellable) { releaseSave.await() }
            return PackageResult.Success(Unit)
        }
    }
}
