/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.download.presentation

import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.domain.mapbuilder.download.BuildEstimate
import bes.max.bmaps.domain.mapbuilder.download.DownloadSizeEstimator
import bes.max.bmaps.domain.providers.BuiltInProviders
import bes.max.bmaps.domain.providers.ElevationDataset
import bes.max.bmaps.feature.constructor.map.presentation.MapChoice
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class MapSaveLifetimeTest {
    private val bounds = BoundingBox(-10.0, -10.0, 10.0, 10.0)
    private val range = ZoomRange(0, 4)
    private val provider = BuiltInProviders.arcGis
    private val root = MapChoice(provider, provider.styles.first())

    @Test
    fun rejectedElevationAreaDoesNotPreventEditingRasterLayers() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = MapSaveSettingsViewModel(DownloadSizeEstimator { emptyFlow() })
            model.initialize(bounds, range, choice = root)
            model.elevation(ElevationDataset.COP30)
            model.addLayer(root)
            assertEquals(1, model.state.value.layers.size)
            model.confirm()
            assertNotNull(model.state.value.error)
            advanceUntilIdle()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun duplicateRestoredLayerIdsLeaveTheDraftEditable() = runTest {
        val layer = AdditionalLayer("duplicate", root)
        val model = MapSaveSettingsViewModel(DownloadSizeEstimator { emptyFlow() })
        model.initialize(bounds, range, MapSaveSettings("Map", bounds, setOf(3), listOf(layer, layer)))
        assertEquals("Map", model.state.value.name)
        assertEquals(2, model.state.value.layers.map { it.id }.distinct().size)
        model.removeLayer(model.state.value.layers.last().id)
        model.confirm()
        assertEquals(layer, model.events.first().layers.single())
    }

    @Test
    fun restoringHiddenBaseWithoutAnEstimatorSourcePreservesVisibility() = runTest {
        val model = MapSaveSettingsViewModel(DownloadSizeEstimator { emptyFlow() })
        model.initialize(bounds, range, MapSaveSettings("Map", bounds, setOf(3), rootVisible = false))
        model.confirm()
        assertFalse(model.events.first().rootVisible)
        model.layerVisibility(null, true)
        model.confirm()
        assertTrue(model.events.first().rootVisible)
    }

    @Test
    fun initializedDialogKeepsItsOriginalSourceAndBounds() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = MapSaveSettingsViewModel(DownloadSizeEstimator { emptyFlow() })
            model.initialize(bounds, range, choice = root)
            model.initialize(BoundingBox(1.0, 1.0, 2.0, 2.0), range)
            model.confirm()
            assertEquals(root, model.source)
            assertEquals(bounds, model.events.first().bounds)
            advanceUntilIdle()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun restoredLayersCannotBeChangedByTheCallerAfterInitialization() = runTest {
        val layers = mutableListOf(AdditionalLayer("a", root), AdditionalLayer("b", root))
        val previous = MapSaveSettings("Map", bounds, setOf(3), layers)
        val model = MapSaveSettingsViewModel(DownloadSizeEstimator { emptyFlow() })
        model.initialize(bounds, range, previous)
        layers.clear()
        assertEquals(listOf("a", "b"), model.state.value.layers.map { it.id })
        model.moveLayer("b", -1)
        model.layerVisibility("a", false)
        model.confirm()
        val saved = model.events.first()
        model.removeLayer("b")
        assertEquals(listOf("b", "a"), saved.layers.map { it.id })
        assertEquals(root, saved.layers.last().choice)
        assertFalse(saved.layers.last().visible)
        assertEquals("a", model.state.value.layers.single().id)
    }

    @Test
    fun lateEstimateCannotReplaceNewZoomFallback() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val late = CompletableDeferred<Unit>()
            val model = MapSaveSettingsViewModel(DownloadSizeEstimator { request ->
                if (request.layers.first().zoomLevels == setOf(4)) object : Flow<BuildEstimate> {
                    override suspend fun collect(collector: FlowCollector<BuildEstimate>) {
                        withContext(NonCancellable) { late.await() }
                        collector.emit(BuildEstimate(999, 999))
                    }
                } else emptyFlow()
            })
            model.initialize(bounds, range, choice = root)
            advanceTimeBy(400)
            model.selectZoomRange(1, 2)
            val fallback = model.state.value.estimate
            late.complete(Unit)
            advanceUntilIdle()
            assertEquals(fallback, model.state.value.estimate)
            assertFalse(model.state.value.estimating)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
