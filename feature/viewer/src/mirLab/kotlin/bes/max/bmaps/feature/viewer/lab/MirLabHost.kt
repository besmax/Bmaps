/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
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
    val revision: Int = 0,
    val viewport: MapViewport = MapViewport(scale = 1.7),
    val playback: MirLabPlayback = MirLabPlayback(),
) {
    fun retry() = copy(revision = revision + 1)
}

internal fun labPackageQuery() = PackageQuery(states = setOf(PackageState.READY))
internal data class LabSource(val id: String?, val name: String, val field: Boolean = false, val asset: String? = null, val region: Int = 0)
internal class LabMap(
    val config: MapConfig,
    val layers: List<TileLayer>,
    val terrain: FieldTerrain? = null,
    val vector: Boolean = false,
    val prepare: (suspend () -> FieldTerrain)? = null,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class MirLabViewModel(
    private val packages: PackageRepository,
    private val annotations: AnnotationRepository? = null,
) : ViewModel() {
    internal val comparison = LabComparison()
    internal val sources = packages.observe(labPackageQuery()).map { result ->
        (result as? PackageResult.Success)?.value?.items.orEmpty()
            .flatMap { item ->
                val regions = item.bounds?.let(WebMercator::splitBounds).orEmpty()
                if (regions.size <= 1) listOf(LabSource(item.id.value, item.name))
                else regions.indices.map { LabSource(item.id.value, "${item.name} · ${it+1}", region = it) }
            }.toPersistentList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList<LabSource>().toPersistentList())

    internal val fields = flow { emit(localFields().toPersistentList()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList<LabSource>().toPersistentList())

    private val atlas = viewModelScope.async(start = CoroutineStart.LAZY) { MirLabAtlas.load() }

    internal suspend fun withMap(source: LabSource, display: suspend (LabMap) -> Unit) {
        if (source.field) {
            display(loadField(requireNotNull(source.asset)))
            return
        }
        if (source.id == null) {
            val world = atlas.await()
            display(LabMap(MapConfig(MirLabAtlas.pyramid, MapViewport(scale = 2.4), maxScale = 12.0),
                listOf(TileLayer("earth", TileSourceFactory { world.open() }))))
            return
        }
        val opened = (packages.open(PackageId(source.id)) as? PackageResult.Success)?.value ?: error("Open failed")
        try {
            val layers = opened.manifest.layers.sortedBy { it.renderOrder }
            require(alignedLayers(layers))
            val first = layers.first()
            val coverage = requireNotNull(offlineCoverage(first, layers.supportsSurfaceDetail()))
            val pyramid = requireNotNull(coverage.mirPyramid(region = source.region))
            val target = offlineInitialViewport(first, source.region, pyramid, 1.0)
            val initial = target.copy(scale = target.scale.coerceIn(2.4,262144.0))
            val config = MapConfig(pyramid, initial, maxScale = 262144.0, availableLevels = coverage.displayLevels())
            val region = requireNotNull(coverage.regions.getOrNull(source.region))
            display(LabMap(config, layers.map { layer ->
                TileLayer(layer.id.value, TileSourceFactory {
                    val source = (opened.openTiles(layer.id) as? PackageResult.Success)?.value ?: error("Layer open failed")
                    if (coverage.detail && layer.content.isBasicVector) surfaceTileSource(source, coverage.levels.last()) else source
                }, layer.opacity.toFloat(), layer.visible)
            }, vector = coverage.detail, prepare = { opened.surface(pyramid,region,annotations) }))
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
        if (source?.id != next.id || source?.asset != next.asset || source?.region != next.region || (source?.field == true) != next.field) retained = null
        source = next
    }

    fun workspace(initial: MapViewport): LabWorkspaceState =
        retained ?: LabWorkspaceState(initial, source?.field == true).also { retained = it }
}

internal class LabWorkspaceState(initial: MapViewport, field: Boolean = false) {
    val host = mutableStateOf(MirLabHost(viewport = initial))
    val split = mutableStateOf(false)
    val options = mutableStateOf(if (field) LabOptions(
        preset = MirLabPreset.RASTER_ONLY, graphics = MapGraphicsMode.Terrain, animated = false,
    ) else LabOptions())
    val playing = mutableStateOf(false)
    val objectsPaused = mutableStateOf(false)
    val animationTime = mutableLongStateOf(0L)
    val draft = mutableStateOf(MirLabEdit.from(MirLabScene(41, MirLabPreset.EDITING, MirLabDensity.N100)))
}
