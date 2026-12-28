/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.core.mapengine.integration.MapRendererEvent
import bes.max.bmaps.core.mapengine.render.RendererRetryBudget
import bes.max.bmaps.core.mapengine.tiles.VectorDetailSource
import bes.max.bmaps.domain.mapbuilder.model.PackageLayer
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.model.isDownloadedVector
import bes.max.bmaps.domain.mapbuilder.repository.OpenedPackage
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

internal class ViewerScene(private val mutableState: MutableStateFlow<ViewerState>) {
    private val annotationChannel = Channel<QueuedAnnotation>(Channel.UNLIMITED)
    val annotationEvents = annotationChannel.receiveAsFlow().mapNotNull { queued ->
        if (queued.owner === renderer && queued.tagged.generation == generation) queued.pyramid to queued.tagged.event
        else null
    }
    private val renderers = MutableStateFlow(MapRenderer())
    val activeRenderer = renderers.asStateFlow()
    val renderer: MapRenderer get() = renderers.value
    private val mutableCamera = MutableStateFlow<MapCameraSnapshot?>(null)
    val camera = mutableCamera.asStateFlow()
    var rendererConfig: MapConfig? = null
        private set
    private var rendererLayers = emptyList<TileLayer>()
    private val recovery = RendererRetryBudget()
    private var rendererStopped = false
    var generation = 0
        private set
    private var viewport = MapViewport()

    fun observe(scope: CoroutineScope, onCamera: () -> Unit) {
        scope.launch {
            renderers.collectLatest { owner ->
                owner.camera.collect { snapshot ->
                    if (owner === renderer && (snapshot == null || snapshot.generation == generation)) {
                        mutableCamera.value = snapshot
                        if (snapshot != null) viewport = snapshot.viewport
                        onCamera()
                    }
                }
            }
        }
        scope.launch {
            renderers.collectLatest { owner -> owner.events.collect { handleEvent(owner, it) } }
        }
    }

    fun activityMap() {
        resetScene()
        val next = TilePyramid(ZoomRange(0, 18))
        mutableState.value = ViewerState(loading = false, annotationPyramid = next, vectorOnly = true)
        setScene(MapConfig(next, maxScale = 262_144.0), emptyList())
    }

    fun retryStopped(): Boolean {
        if (!rendererStopped) return false
        recovery.reset()
        restartRenderer()
        return true
    }

    fun handleEvent(owner: MapRenderer, tagged: MapRendererEvent) {
        if (rendererStopped || owner !== renderer || tagged.generation != generation) return
        if (tagged.event is MapEvent.Tap || tagged.event is MapEvent.ViewportChanged) {
            mutableState.value.annotationPyramid?.let { annotationChannel.trySend(QueuedAnnotation(owner, it, tagged)) }
        }
        when (val event = tagged.event) {
            is MapEvent.ViewportChanged -> viewport = event.viewport
            is MapEvent.TileLoaded -> mutableState.update { it.copy(loading = false) }
            is MapEvent.TileMissing -> mutableState.update { it.copy(loading = false, tileWarning = Res.string.viewer_missing_tile) }
            is MapEvent.TileFailed -> mutableState.update { it.copy(loading = false, tileWarning = Res.string.viewer_tile_error) }
            is MapEvent.Unavailable -> rendererFailed(owner, event.reason)
            else -> Unit
        }
    }

    suspend fun runRenderers() {
        renderers.collectLatest { owner ->
            try {
                owner.run()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                rendererFailed(owner)
            }
        }
    }

    fun resetScene() {
        retireContent()
        if (rendererStopped) renderers.value = MapRenderer()
        rendererConfig = null
        rendererLayers = emptyList()
        rendererStopped = false
        recovery.reset()
    }

    fun configure(session: OpenedPackage, level: Int?) {
        val state = mutableState.value
        val manifest = state.manifest ?: return
        val layers = if (state.layersVisible) state.layerDraft else manifest.layers.sortedBy { it.renderOrder }
        if (!alignedLayers(layers)) {
            mutableState.update { it.copy(loading = false, error = Res.string.layer_alignment_error) }
            return
        }
        val layer = manifest.layers.first()
        val region = state.region
        val coverage = offlineCoverage(layer, layers.supportsVectorDetail())
        val automatic = coverage?.mirPyramid(region = region)
        val selected = if (level == null && automatic == null) state.levels.firstOrNull() else level
        val next = if (selected == null) automatic else coverage?.mirPyramid(selected, region)
        if (next == null) {
            resetScene()
            mutableState.update { it.copy(loading = false, error = Res.string.viewer_render_error) }
            return
        }
        val previous = state.annotationPyramid
        val latest = renderer.camera.value?.takeIf { it.generation == generation && it.pyramid == previous }
        val minimumScale = if (selected == null) 1.0 else next.explicitMinimumScale()
        val initial = when {
            previous == null -> offlineInitialViewport(layer, region, next, minimumScale)
            previous == next && rendererConfig?.minScale == minimumScale -> latest?.viewport ?: viewport
            latest != null -> next.offlineRendererViewport(latest, minimumScale)
            else -> next.retainOfflineViewport(previous, viewport, minimumScale)
        }
        if (rendererStopped) resetScene() else retireContent(clear = false)
        val changed = MapEvent.ViewportChanged(initial, MapWindow(0.0, 0.0, 1.0, 1.0))
        annotationChannel.trySend(QueuedAnnotation(renderer, next, MapRendererEvent(generation, changed)))
        mutableState.update { it.copy(annotationPyramid = next, automaticAvailable = automatic != null,
            selectedLevel = selected, loading = true, error = null, tileWarning = null) }
        val availableLevels = coverage?.displayLevels()?.takeIf {
            selected == null && it.size < next.levels.max - next.levels.min + 1
        }?.toSet()
        val config = MapConfig(next, initialViewport = initial, minScale = minimumScale, availableLevels = availableLevels,
            interactions = MapInteractions(
                expandMirPinTargets = true,
                cameraBounds = MapCameraBounds.CenterInside,
                elasticOverscroll = true,
            ))
        val detailLevel = coverage?.levels?.lastOrNull()?.takeIf { selected == null }
        setScene(config, layers.map { tileLayer(session, it, detailLevel) })
        if (layers.none { it.visible && it.opacity > 0 }) mutableState.update { it.copy(loading = false) }
    }

    private fun tileLayer(session: OpenedPackage, item: PackageLayer, detailLevel: Int?): TileLayer =
        TileLayer(item.id.value, TileSourceFactory {
            when (val result = session.openTiles(item.id)) {
                is PackageResult.Success -> if (item.isDownloadedVector && detailLevel != null) {
                    VectorDetailSource(result.value, detailLevel)
                } else result.value
                is PackageResult.Failure -> error("Cannot open local tile source")
            }
        }, item.opacity.toFloat(), visible = item.visible)

    private fun retireContent(clear: Boolean = true) {
        generation++
        mutableCamera.value = null
        if (clear) renderer.clearContent()
    }

    private fun setScene(config: MapConfig, layers: List<TileLayer>) {
        rendererConfig = config
        rendererLayers = layers
        viewport = config.initialViewport
        renderer.setContent(generation, config, layers)
    }

    private fun rendererFailed(owner: MapRenderer, reason: MapUnavailableReason = MapUnavailableReason.INITIALIZATION) {
        if (owner !== renderer || rendererStopped || rendererConfig == null) return
        owner.camera.value?.takeIf { it.generation == generation }?.let { viewport = it.viewport }
        if (reason == MapUnavailableReason.INITIALIZATION && recovery.tryRestart()) {
            restartRenderer()
        } else {
            rendererStopped = true
            retireContent()
            mutableState.update { it.copy(loading = false, error = Res.string.viewer_render_error) }
        }
    }

    private fun restartRenderer() {
        val config = rendererConfig ?: return
        retireContent()
        rendererStopped = false
        renderers.value = MapRenderer()
        setScene(config.copy(initialViewport = viewport), rendererLayers)
        mutableState.update { it.copy(loading = rendererLayers.any { layer -> layer.visible && layer.opacity > 0 }, error = null) }
    }

    private class QueuedAnnotation(val owner: MapRenderer, val pyramid: TilePyramid, val tagged: MapRendererEvent)
}
