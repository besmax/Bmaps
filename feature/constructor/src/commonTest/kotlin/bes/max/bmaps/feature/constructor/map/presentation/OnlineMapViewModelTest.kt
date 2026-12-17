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

    @Test fun selectionRetryPreservesViewportAndIgnoresRetiredEvents() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            var opens = 0
            val model = OnlineMapViewModel(ProviderRegistry.builtIn(), OnlineSourceOpener { opens++; OnlineSourceResult.Failed(OnlineSourceFailure.MISSING_CREDENTIAL) })
            owner.put("online-map", model)
            runCurrent()
            val first = assertNotNull(model.state.value.session)
            assertEquals(0, opens)
            val viewport = MapViewport(MapPoint(0.4, 0.6), 2.0)
            model.onEvent(first.generation, MapEvent.ViewportChanged(viewport))
            model.onEvent(first.generation, MapEvent.TileFailed("online", TileKey(0, 0, 0), TileReadFailure.NETWORK))
            assertEquals(Res.string.tile_connection_error, model.state.value.error)
            model.retry()
            val retry = assertNotNull(model.state.value.session)
            assertEquals(viewport, retry.config.initialViewport)
            model.onEvent(first.generation, MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION))
            assertNull(model.state.value.error)
            val blocked = model.state.value.choices.first { it.provider.id.value == "yandex" }
            model.select(blocked)
            assertNotNull(model.state.value.session)
            assertEquals(0, opens)
            model.select(model.state.value.choices.first { it.provider.id.value == "thunderforest" })
            val keyed = assertNotNull(model.state.value.session)
            assertFailsWith<IllegalStateException> { keyed.layers.single().source.open() }
            assertEquals(Res.string.provider_key_required, model.state.value.error)
        } finally {
            try {
                owner.clear()
                runCurrent()
            } finally { Dispatchers.resetMain() }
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
