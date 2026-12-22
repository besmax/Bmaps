/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation

import bes.max.bmaps.core.mapengine.integration.MapRenderer

import bes.max.bmaps.core.mapengine.render.RendererRetryBudget
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.feature.constructor.map.fixture.openFixtureTileSource
import bmaps.feature.constructor.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

data class FixtureState(val error: StringResource? = null)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class FixtureViewModel : ViewModel() {
    private val mutableState = MutableStateFlow(FixtureState())
    val state = mutableState.asStateFlow()
    val renderer = MapRenderer()

    private var generation = -1
    private val recovery = RendererRetryBudget()
    private var retired = false
    private var viewport = MapViewport()

    init {
        viewModelScope.launch { renderer.events.collect { onEvent(it.generation, it.event) } }
        viewModelScope.launch { renderer.run() }
        start()
    }

    internal fun retry() {
        recovery.reset()
        start()
    }

    private fun start() {
        renderer.camera.value?.takeIf { it.generation == generation }?.let { viewport = it.viewport }
        retired = false
        mutableState.value = FixtureState()
        renderer.setContent(++generation, MapConfig(TilePyramid(ZoomRange(0, 3)), viewport),
            listOf(TileLayer("sample", TileSourceFactory { openFixtureTileSource() })))
    }

    internal fun onEvent(token: Int, event: MapEvent) {
        if (token != generation || retired) return
        when (event) {
            is MapEvent.ViewportChanged -> viewport = event.viewport
            is MapEvent.Unavailable -> {
                if (event.reason == MapUnavailableReason.INITIALIZATION && recovery.tryRestart()) {
                    start()
                } else {
                    retired = true
                    renderer.clearContent()
                    mutableState.value = FixtureState(Res.string.sample_map_unavailable)
                }
            }
            is MapEvent.TileFailed -> mutableState.value = FixtureState(Res.string.sample_tile_unavailable)
            else -> Unit
        }
    }
}
