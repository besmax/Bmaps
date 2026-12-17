/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import androidx.lifecycle.ViewModelStore
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineRendererSwitchTest {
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
