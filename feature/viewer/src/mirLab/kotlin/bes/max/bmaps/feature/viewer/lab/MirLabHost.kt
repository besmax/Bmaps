/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.*
import bes.max.bmaps.domain.mapbuilder.repository.PackageQuery
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bes.max.bmaps.feature.viewer.map.presentation.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.collections.immutable.toPersistentList

internal data class MirLabHost(
    val mir: Boolean = true,
    val revision: Int = 0,
    val viewport: MapViewport = MapViewport(scale = 1.7),
    val playback: MirLabPlayback = MirLabPlayback(),
    val rollback: Boolean? = null,
) {
    fun switch() = copy(mir = !mir, revision = revision + 1, rollback = mir)
    fun failed(from: Int) = if (from != revision || rollback == null) this
        else copy(mir = rollback, revision = revision + 1, rollback = null)
}

internal fun labPackageQuery() = PackageQuery(states = setOf(PackageState.READY))
internal data class LabSource(val id: String?, val name: String)
internal class LabMap(val config: RasterMapConfig, val layers: List<RasterLayer>)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class MirLabViewModel(private val packages: PackageRepository) : ViewModel() {
    internal val comparison = LabComparison()
    internal val sources = packages.observe(labPackageQuery()).map { result ->
        (result as? PackageResult.Success)?.value?.items.orEmpty()
            .map { LabSource(it.id.value, it.name) }.toPersistentList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList<LabSource>().toPersistentList())

    private val atlas = viewModelScope.async(start = CoroutineStart.LAZY) { MirLabAtlas.load() }

    internal suspend fun withMap(source: LabSource, display: suspend (LabMap) -> Unit) {
        if (source.id == null) {
            val world = atlas.await()
            display(LabMap(RasterMapConfig(MirLabAtlas.pyramid, MapViewport(scale = 2.4), maxScale = 12.0),
                listOf(RasterLayer("earth", TileSourceFactory { world.open() }))))
            return
        }
        val opened = (packages.open(PackageId(source.id)) as? PackageResult.Success)?.value ?: error("Open failed")
        try {
            val layers = opened.manifest.layers.sortedBy { it.renderOrder }
            require(alignedLayers(layers))
            val first = layers.first()
            val pyramid = offlineAutomaticPyramid(first) ?: error("No common pyramid")
            val initial = offlineInitialViewport(first, 0, pyramid, 1.0).copy(scale = 2.4)
            val config = RasterMapConfig(pyramid, initial, maxScale = 262144.0)
            display(LabMap(config, layers.map { layer ->
                RasterLayer(layer.id.value, TileSourceFactory {
                    (opened.openTiles(layer.id) as? PackageResult.Success)?.value ?: error("Layer open failed")
                }, layer.opacity.toFloat(), layer.visible)
            }))
        } finally {
            withContext(NonCancellable) { opened.close() }
        }
    }
}


internal class LabComparison {
    var source by mutableStateOf<LabSource?>(null)
        private set
    private var retained: LabWorkspaceState? = null

    fun select(next: LabSource) {
        if (source?.id != next.id) retained = null
        source = next
    }

    fun workspace(initial: MapViewport): LabWorkspaceState =
        retained ?: LabWorkspaceState(initial).also { retained = it }
}

internal class LabWorkspaceState(initial: MapViewport) {
    val host = mutableStateOf(MirLabHost(viewport = initial))
    val split = mutableStateOf(false)
    val options = mutableStateOf(LabOptions())
    val playing = mutableStateOf(false)
    val objectsPaused = mutableStateOf(false)
    val animationTime = mutableLongStateOf(0L)
    val draft = mutableStateOf(MirLabEdit.from(MirLabScene(41, MirLabPreset.EDITING, MirLabDensity.N100)))
}
