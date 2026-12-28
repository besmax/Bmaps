/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.domain.providers.*
import kotlin.test.*
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineCatalogTest {
    @Test
    fun pickerOmitsVectorSourcesAndReturnsTheOriginalRasterChoice() {
        val raster = BuiltInProviders.arcGis.let { MapChoice(it, it.styles.first()) }
        val vector = BuiltInProviders.openFreeMap.let { MapChoice(it, it.styles.first()) }
        val state = OnlineMapState(choices = persistentListOf(vector, raster))
        val item = state.layerOptions().single()
        assertSame(raster, state.choice(item))
        assertEquals(raster.provider.name, item.providerName)
        assertNull(OnlineMapState().choice(item))
    }

    @Test
    fun emptyCatalogShowsRetryAndRepeatedTapsShareOneLoad() = checkRetry { emptyList() }

    @Test
    fun providerCancellationDoesNotDisableRetry() = checkRetry { throw CancellationException("Provider stopped") }

    private fun checkRetry(firstRead: suspend () -> List<TileProvider>) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        val response = CompletableDeferred<List<TileProvider>>()
        var reads = 0
        val providers = object : ProviderRepository {
            override suspend fun list() = if (++reads == 1) firstRead() else response.await()
            override suspend fun find(id: ProviderId): TileProvider? = null
        }
        try {
            val model = OnlineMapViewModel(providers, OnlineSourceOpener { error("No surface") })
            owner.put("online", model)
            runCurrent()
            assertNotNull(model.state.value.error)
            repeat(2) { model.retry() }
            runCurrent()
            assertTrue(model.state.value.loading)
            assertEquals(2, reads)
            response.complete(listOf(BuiltInProviders.arcGis))
            runCurrent()
            assertEquals(BuiltInProviders.arcGis, model.state.value.selected?.provider)
            assertNull(model.state.value.error)
        } finally {
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }
}
