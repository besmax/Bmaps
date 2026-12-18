/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation
import androidx.lifecycle.ViewModelStore
import bmaps.feature.constructor.generated.resources.*
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.providers.*
import bes.max.bmaps.feature.constructor.selection.presentation.AreaSelectionViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineMapViewModelTest {
    @Test fun vectorEconomyChangesWithoutReopeningTheSource() = runTest {
        checkMap(OnlineSourceOpener { error("No surface") }) {
            select(state.value.choices.single { it.provider == BuiltInProviders.openFreeMap })
            val original = assertNotNull(state.value.session)
            assertFalse(renderer.vectorEconomy.value)
            assertEquals(17, original.config.pyramid.levels.max)
            renderer.setVectorEconomy(true)
            assertTrue(renderer.vectorEconomy.value)
            assertSame(original, state.value.session)
            renderer.setVectorEconomy(false)
            assertFalse(renderer.vectorEconomy.value)
            assertSame(original, state.value.session)
        }
    }

    @Test fun vectorPreviewKeepsStreetZoomWithoutOfferingRasterDownload() {
        val provider = BuiltInProviders.openFreeMap
        val choice = MapChoice(provider, provider.styles.single())
        assertNull(choice.unavailableReason)
        assertFalse(choice.supportsAreaSelection)
        val config = assertNotNull(rasterConfig(provider.config, MapViewport(scale = 131072.0)))
        assertEquals(ZoomRange(0, 14), config.pyramid.levels)
        assertEquals(512, config.pyramid.tileSize)
        assertTrue(config.initialViewport.scale >= 16384.0)
        assertTrue(MapChoice(BuiltInProviders.osm, BuiltInProviders.osm.styles.first()).supportsAreaSelection)
    }

    @Test fun fullWorldNeverChangesSourceLevelsWhenZoomingOrRotating() {
        val source = BuiltInProviders.osm.config.copy(levelLimits = LevelLimitsConfig(0, 52))
        for (scale in listOf(1.0, 65_536.0)) {
            val world = MapViewport(MapPoint(.77, .12), scale, 37.0)
            val session = assertNotNull(rasterConfig(source, world))
            assertEquals(ZoomRange(0, 52), session.pyramid.levels)
            assertEquals(world, session.initialViewport)
            assertEquals(false, session.interactions.rotation)
            assertTrue(session.interactions.zoom && session.interactions.pan)
            val edge = (1L shl 52) - 1
            assertEquals(TileKey(52, edge, edge), session.pyramid.sourceKey(52, edge, edge))
        }
        assertNull(rasterConfig(source.copy(levelLimits = LevelLimitsConfig(0, 53))))
    }

    @Test fun highMinimumUsesOnlyDeclaredLevelsWithoutOverflowingWorldDimensions() {
        val config = assertNotNull(rasterConfig(ProviderConfig(levelLimits = LevelLimitsConfig(45, 52))))
        assertEquals((45..52).toSet(), config.availableLevels)
        val edge = (1L shl 45) - 1
        assertEquals(TileKey(45, edge, edge), config.pyramid.sourceKey(45 - config.pyramid.levels.min, edge, edge))
    }

    @Test fun fixtureReplacesOnlineContentAndRetiresItsFactory() = withMap {
        val choice = checkNotNull(state.value.selected)
        val online = checkNotNull(state.value.session)
        assertFalse(state.value.fixture)
        val position = MapViewport(MapPoint(.41, .61), 2.0)
        onEvent(online.generation, MapEvent.ViewportChanged(position))
        fun show(fixture: Boolean) = display(choice.provider.id.value, choice.style.id.value, fixture)
        show(true)
        val fixture = checkNotNull(state.value.session)
        assertTrue(state.value.fixture)
        assertTrue(fixture.generation > online.generation)
        assertEquals("fixture", fixture.layers.single().id)
        assertEquals(position, fixture.config.initialViewport)
        assertFailsWith<CancellationException> { online.layers.single().source.open() }
        onEvent(online.generation, MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION))
        assertNull(state.value.error)
        show(true)
        assertSame(fixture, state.value.session)
        retry()
        val retry = checkNotNull(state.value.session)
        assertEquals("fixture", retry.layers.single().id)
        show(false)
        val restored = checkNotNull(state.value.session)
        assertFalse(state.value.fixture)
        assertTrue(restored.generation > retry.generation)
        assertEquals(online.layers.single().id, restored.layers.single().id)
        assertFailsWith<CancellationException> { retry.layers.single().source.open() }
    }

    @Test fun boundedFixtureRecoveryKeepsRotationSelectionWindowAndManualRetry() = withMap {
        val choice = checkNotNull(state.value.selected)
        display(choice.provider.id.value, choice.style.id.value, true)
        val position = MapViewport(MapPoint(.23, .42), 4.0, -47.0)
        val window = MapWindow(.12, .31, .34, .53)
        val failure = MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)
        val original = checkNotNull(state.value.session)
        onEvent(original.generation, MapEvent.ViewportChanged(position, window))
        val area = AreaSelectionViewModel()
        area.updateWindow(window, position.rotation)
        area.choose()
        area.startDrawing(.2f, .3f)
        area.draw(.6f, .7f)
        val drawing = area.state.value
        assertTrue(drawing.drawing)
        repeat(2) {
            val before = checkNotNull(state.value.session)
            onEvent(before.generation, failure)
            val recovered = checkNotNull(state.value.session)
            assertTrue(recovered.generation > before.generation)
            assertEquals(position, recovered.config.initialViewport)
            assertEquals("fixture", recovered.layers.single().id)
            assertEquals(choice, state.value.selected)
            assertEquals(window, state.value.visibleWindow)
            assertEquals(position.rotation, state.value.rotation)
            area.updateWindow(state.value.visibleWindow, state.value.rotation)
            assertEquals(drawing, area.state.value)
            assertNull(state.value.error)
            assertFailsWith<CancellationException> { before.layers.single().source.open() }
            onEvent(before.generation, failure)
            onEvent(before.generation, MapEvent.ViewportChanged(MapViewport()))
            assertSame(recovered, state.value.session)
            onEvent(recovered.generation, MapEvent.TileLoaded("fixture", TileKey(0, 0, 0)))
        }
        val last = checkNotNull(state.value.session)
        onEvent(last.generation, failure)
        assertFalse(state.value.loading)
        assertEquals(Res.string.map_display_error, state.value.error)
        assertEquals(window, state.value.visibleWindow)
        onEvent(last.generation, MapEvent.ViewportChanged(MapViewport()))
        assertFailsWith<CancellationException> { last.layers.single().source.open() }
        retry()
        val manual = checkNotNull(state.value.session)
        assertEquals(position, manual.config.initialViewport)
        area.updateWindow(state.value.visibleWindow, state.value.rotation)
        assertEquals(drawing, area.state.value)
        area.finishDrawing()
        assertNotNull(area.state.value.bounds)
        assertEquals("fixture", manual.layers.single().id)
        assertNull(state.value.error)
        onEvent(manual.generation, failure)
        assertTrue(checkNotNull(state.value.session).generation > manual.generation)
    }

    @Test fun sourceReplacementRestoresRecoveryBudgetAndKeepsOnlineStyle() = withMap {
        val failure = MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)
        repeat(2) { onEvent(checkNotNull(state.value.session).generation, failure) }
        val old = checkNotNull(state.value.session)
        val editorWindow = MapWindow(.2, .2, .6, .6)
        onEvent(old.generation, MapEvent.ViewportChanged(MapViewport(), editorWindow))
        val choice = state.value.choices.first { it.provider.id.value == "thunderforest" }
        select(choice)
        assertEquals(editorWindow, state.value.visibleWindow)
        val selected = checkNotNull(state.value.session)
        val id = selected.layers.single().id
        assertNotEquals(old.layers.single().id, id)
        onEvent(old.generation, failure)
        onEvent(selected.generation, MapEvent.TileMissing(id, TileKey(0, 0, 0)))
        assertSame(selected, state.value.session)
        onEvent(selected.generation, failure)
        val recovered = checkNotNull(state.value.session)
        assertTrue(recovered.generation > selected.generation)
        assertEquals(choice, state.value.selected)
        assertEquals(id, recovered.layers.single().id)
        assertNull(state.value.error)
    }

    @Test fun standaloneSampleRetiresFailedGenerationsAndCanRetry() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val model = FixtureViewModel()
            owner.put("fixture", model)
            runCurrent()
            val failure = MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)
            model.onEvent(0, failure)
            model.onEvent(0, failure)
            model.onEvent(1, failure)
            assertNull(model.state.value.error)
            model.onEvent(2, failure)
            assertEquals(Res.string.sample_map_unavailable, model.state.value.error)
            model.retry()
            model.onEvent(2, failure)
            assertNull(model.state.value.error)
            model.onEvent(3, MapEvent.TileFailed("sample", TileKey(0, 0, 0), TileReadFailure.IO))
            assertEquals(Res.string.sample_tile_unavailable, model.state.value.error)
        } finally {
            try {
                owner.clear()
                runCurrent()
            } finally { Dispatchers.resetMain() }
        }
    }

    @Test fun delayedOnlineOpenClosesAfterFixtureReplacement() = runTest {
        val deferred = CompletableDeferred<OnlineSourceResult>()
        var closes = 0
        val source = object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult = error("Retired source")
            override suspend fun close() { closes++ }
        }
        checkMap(OnlineSourceOpener { deferred.await() }) {
            val first = checkNotNull(state.value.session)
            val opening = async(start = CoroutineStart.UNDISPATCHED) { first.layers.single().source.open() }
            val choice = checkNotNull(state.value.selected)
            display(choice.provider.id.value, choice.style.id.value, true)
            deferred.complete(OnlineSourceResult.Available(source))
            assertFailsWith<CancellationException> { opening.await() }
            assertEquals(1, closes)
            assertNull(state.value.error)
        }
    }

    private fun withMap(block: suspend OnlineMapViewModel.() -> Unit) = runTest {
        checkMap(OnlineSourceOpener { error("Unexpected provider open") }, block)
    }

    private suspend fun TestScope.checkMap(opener: OnlineSourceOpener, block: suspend OnlineMapViewModel.() -> Unit) {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val model = OnlineMapViewModel(ProviderRegistry.builtIn(), opener)
            owner.put("online-map", model)
            runCurrent()
            model.block()
        } finally {
            try {
                owner.clear()
                runCurrent()
            } finally { Dispatchers.resetMain() }
        }
    }

    @Test fun selectionRetryPreservesViewportAndIgnoresRetiredEvents() = runTest {
        var opens = 0
        checkMap(OnlineSourceOpener {
            opens++
            OnlineSourceResult.Failed(OnlineSourceFailure.MISSING_CREDENTIAL)
        }) {
            val first = assertNotNull(state.value.session)
            assertEquals(0, opens)
            val viewport = MapViewport(MapPoint(0.4, 0.6), 2.0)
            onEvent(first.generation, MapEvent.ViewportChanged(viewport))
            onEvent(first.generation, MapEvent.TileFailed(first.layers.single().id, TileKey(0, 0, 0), TileReadFailure.NETWORK))
            assertEquals(Res.string.tile_connection_error, state.value.error)
            retry()
            val retry = assertNotNull(state.value.session)
            assertEquals(viewport, retry.config.initialViewport)
            onEvent(first.generation, MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION))
            assertNull(state.value.error)
            val blocked = state.value.choices.first { it.provider.id.value == "yandex" }
            select(blocked)
            assertNotNull(state.value.session)
            assertEquals(0, opens)
            select(state.value.choices.first { it.provider.id.value == "thunderforest" })
            val keyed = assertNotNull(state.value.session)
            assertEquals(viewport, keyed.config.initialViewport)
            assertFailsWith<IllegalStateException> { keyed.layers.single().source.open() }
            onEvent(keyed.generation, MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION))
            assertSame(keyed, state.value.session)
            assertEquals(Res.string.provider_key_required, state.value.error)
            assertEquals(1, opens)
        }
    }

    @Test fun validatesGlobalMatricesWithoutTruncatingSourceLevels() {
        assertEquals(19, rasterConfig(BuiltInProviders.osm.config)?.pyramid?.levels?.max)
        assertEquals(22, rasterConfig(BuiltInProviders.thunderforest.config)?.pyramid?.levels?.max)
        assertEquals(22, rasterConfig(ProviderConfig(levelLimits = LevelLimitsConfig(22, 22)))?.pyramid?.levels?.min)
        assertNull(rasterConfig(ProviderConfig()))
        assertEquals(23, rasterConfig(ProviderConfig(levelLimits = LevelLimitsConfig(0, 23)), MapViewport(MapPoint(0.5, 0.5), 65536.0))?.pyramid?.levels?.max)
        assertNull(rasterConfig(BuiltInProviders.osm.config.copy(tileMatrix = TileMatrixConfig(tileHeight = 512))))
        assertNull(rasterConfig(BuiltInProviders.osm.config.copy(initialViewport = InitScaleAndScrollConfig(scale = Double.NaN))))
    }
}
