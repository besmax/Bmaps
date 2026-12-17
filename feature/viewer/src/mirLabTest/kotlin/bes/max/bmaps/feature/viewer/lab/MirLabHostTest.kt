/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.PackageState
import bes.max.bmaps.feature.viewer.map.presentation.LocalOnlyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlin.test.*

class MirLabHostTest {
    @Test fun onlyCompletedPackagesMayBeOpened() {
        assertEquals(setOf(PackageState.READY), labPackageQuery().states)
    }

    @Test fun retryPreservesPoseAndSelectionAndRetiresThePreviousGeneration() {
        val first = MirLabHost(viewport = MapViewport(MapPoint(.65, .4), 3.0),
            playback = MirLabPlayback(1890, true, 17, 17))
        assertEquals(first.copy(revision = 1), first.retry())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun splitPanesShareOneSparsePackageButOwnIndependentRenderersAndRequestSeparateReaders() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val repository = LocalOnlyRepository()
            val layer = repository.manifest.layers.single().copy(zoomRange = ZoomRange(0, 40), zoomLevels = setOf(0, 40))
            repository.manifest = repository.manifest.copy(zoomRange = layer.zoomRange, layers = listOf(layer))
            val model = MirLabViewModel(repository)
            owner.put("lab", model)
            model.withMap(LabSource(repository.id.value, "Offline")) { map ->
                val session = LabSession(map, this)
                val first = LabPaneSession(session, 1.0..12.0)
                val second = LabPaneSession(session, 1.0..12.0)
                assertNotSame(first.renderer, second.renderer)
                assertNotSame(first.renderer.controller, second.renderer.controller)
                assertEquals(first.config, second.config)
                assertEquals(setOf(0, 40), first.config.availableLevels)
                for (pane in listOf(first, second)) {
                    // This repository records each open and returns a missing source.
                    assertFailsWith<IllegalStateException> { pane.session.map.layers.single().source.open() }
                }
                assertEquals(2, repository.tileOpens)
                assertEquals(listOf("open"), repository.operations)
            }
            assertEquals(listOf("open", "close"), repository.operations)
        } finally {
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }
}
