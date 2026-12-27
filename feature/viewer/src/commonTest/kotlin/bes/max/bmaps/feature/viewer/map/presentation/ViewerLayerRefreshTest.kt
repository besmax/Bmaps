/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.domain.mapbuilder.model.LayerId
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.repository.LayerPresentation
import bes.max.bmaps.domain.mapbuilder.repository.OpenedPackage
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ViewerLayerRefreshTest {
    @Test
    fun completingSavePreservesRefreshedLayerMetadata() = refreshDuringSave(false)

    @Test
    fun newLayerSetKeepsItsOwnPresentation() = refreshDuringSave(true)

    @Test
    fun retryRetiresLayerDraftUntilPackageIsOpen() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val local = LocalOnlyRepository()
            val model = ViewerViewModel(local)
            owner.put("viewer", model)
            model.open(local.id)
            runCurrent()
            model.showLayers()
            assertEquals(local.manifest.layers, model.state.value.layerDraft)
            model.retry()
            model.showLayers()
            assertFalse(model.state.value.layersVisible)
            assertEquals(emptyList(), model.state.value.layerDraft)
            runCurrent()
            model.showLayers()
            assertEquals(local.manifest.layers, model.state.value.layerDraft)
        } finally {
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun refreshDuringSave(addLayer: Boolean) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        val local = LocalOnlyRepository()
        val saved = CompletableDeferred<Unit>()
        var saving = false
        val repository = object : PackageRepository by local {
            override suspend fun open(id: PackageId): PackageResult<OpenedPackage> {
                check(!saving || saved.isCompleted)
                return local.open(id)
            }

            override suspend fun setLayerPresentation(id: PackageId, layers: List<LayerPresentation>): PackageResult<Unit> {
                saving = true
                saved.await()
                if (!addLayer) return local.setLayerPresentation(id, layers)
                return PackageResult.Success(Unit)
            }
        }
        try {
            val model = ViewerViewModel(repository)
            owner.put("viewer", model)
            model.open(local.id)
            runCurrent()
            val layer = local.manifest.layers.single()
            model.showLayers()
            model.layerAppearance(layer.id, true, 0.4)
            model.saveLayers()
            runCurrent()
            val updated = layer.copy(name = "Updated")
            val layers = if (addLayer) {
                listOf(updated.copy(renderOrder = 1), layer.copy(id = LayerId("relief"), renderOrder = 0))
            } else listOf(updated)
            local.manifest = local.manifest.copy(layers = layers)
            model.refreshRelief()
            runCurrent()
            assertEquals(null, model.state.value.error)
            model.showLayers()
            val openedWhileSaving = model.state.value.layersVisible
            saved.complete(Unit)
            runCurrent()
            val expected = if (addLayer) layers else listOf(updated.copy(opacity = 0.4))
            assertEquals(expected, model.state.value.manifest?.layers)
            assertFalse(openedWhileSaving)
            assertFalse(model.state.value.busy)
        } finally {
            saved.complete(Unit)
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }
}
