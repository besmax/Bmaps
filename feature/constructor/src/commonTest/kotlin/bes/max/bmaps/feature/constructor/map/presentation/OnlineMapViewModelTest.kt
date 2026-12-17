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
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineMapViewModelTest {
    @Test fun mirKeepsFullWorldLevelsAtInitialScale() {
        val source = BuiltInProviders.osm.config.copy(levelLimits = LevelLimitsConfig(0, 27))
        val world = MapViewport(MapPoint(.77, .12), 1.0)
        val session = assertNotNull(rasterConfig(source, world, mir = true))
        assertEquals(ZoomRange(0, 27), session.pyramid.levels)
        assertEquals(world, session.pyramid.worldViewport(session.initialViewport))
        assertNull(session.pyramid.engineSize())
        assertNotNull(rasterConfig(source, world)?.pyramid?.engineSize())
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

    @Test fun initializationFallsBackOnceAndKeepsFixtureAndCamera() = withMap {
        val choice = checkNotNull(state.value.selected)
        display(choice.provider.id.value, choice.style.id.value, true)
        val original = renderer
        val first = checkNotNull(state.value.session)
        val position = MapViewport(MapPoint(.23, .42), 4.0)
        onEvent(first.generation, MapEvent.ViewportChanged(position))
        val failure = MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)
        onEvent(first.generation, failure)
        val reference = checkNotNull(state.value.session)
        assertFalse(renderer.usesMir)
        if (original.usesMir) {
            assertTrue(reference.generation > first.generation)
            assertEquals(position, reference.config.initialViewport)
            assertEquals("fixture", reference.layers.single().id)
            onEvent(first.generation, failure)
            assertNull(state.value.error)
            onEvent(reference.generation, failure)
        }
        assertSame(reference, state.value.session)
        assertNotNull(state.value.error)
    }

    @Test fun onlineFallbackPreservesStyleAfterTileWarning() = withMap {
        val first = checkNotNull(state.value.session)
        val choice = state.value.choices.first { it.provider.id.value == "thunderforest" }
        select(choice)
        val selected = checkNotNull(state.value.session)
        val id = selected.layers.single().id
        assertNotEquals(first.layers.single().id, id)
        val original = renderer
        onEvent(selected.generation, MapEvent.TileMissing(id, TileKey(0, 0, 0)))
        assertSame(original, renderer)
        onEvent(selected.generation, MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION))
        assertFalse(renderer.usesMir)
        assertEquals(choice, state.value.selected)
        assertEquals(id, state.value.session?.layers?.single()?.id)
        retry()
        assertFalse(renderer.usesMir)
        assertEquals(id, state.value.session?.layers?.single()?.id)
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
            assertEquals(viewport, keyed.config.pyramid.worldViewport(keyed.config.initialViewport))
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
