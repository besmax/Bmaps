/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.camera.CameraMoveOutcome
import bes.max.bmaps.core.mapengine.camera.CameraMoveResult
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.core.mapengine.integration.MapRendererEvent

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.render.RendererRetryBudget
import bes.max.bmaps.core.mapengine.tiles.VectorDetailSource
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.isDownloadedVector
import bes.max.bmaps.domain.mapbuilder.model.LayerId
import bes.max.bmaps.domain.mapbuilder.model.MapAvatar
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageLayer
import bes.max.bmaps.domain.mapbuilder.model.PackageManifest
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.model.PackageSummary
import bes.max.bmaps.domain.mapbuilder.repository.LayerPresentation
import bes.max.bmaps.domain.mapbuilder.repository.OpenedPackage
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bes.max.bmaps.feature.viewer.activity.presentation.TrackLine
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlin.math.pow
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.jetbrains.compose.resources.StringResource


data class ViewerState(
    val summary: PackageSummary? = null,
    val manifest: PackageManifest? = null,
    val loading: Boolean = true,
    val error: StringResource? = null,
    val tileWarning: StringResource? = null,
    val selectedLevel: Int? = null,
    val levels: List<Int> = emptyList(),
    val automaticAvailable: Boolean = false,
    val region: Int = 0,
    val regionCount: Int = 1,
    val immersive: Boolean = false,
    val details: Boolean = false,
    val layersVisible: Boolean = false,
    val reliefDialogVisible: Boolean = false,
    val layerDraft: List<PackageLayer> = emptyList(),
    val attributionVisible: Boolean = false,
    val busy: Boolean = false,
    val annotationPyramid: TilePyramid? = null,
    val vectorOnly: Boolean = false,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class ViewerViewModel(private val packages: PackageRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(ViewerState())
    val state = mutableState.asStateFlow()
    private val channel = Channel<StringResource>(Channel.BUFFERED)
    val events = channel.receiveAsFlow()
    private class QueuedAnnotation(val owner: MapRenderer, val pyramid: TilePyramid, val tagged: MapRendererEvent)

    private val annotationChannel = Channel<QueuedAnnotation>(Channel.UNLIMITED)
    val annotationEvents = annotationChannel.receiveAsFlow().mapNotNull { queued ->
        if (queued.owner === renderer && queued.tagged.generation == generation) queued.pyramid to queued.tagged.event
        else null
    }
    private val renderers = MutableStateFlow(MapRenderer())
    internal val activeRenderer = renderers.asStateFlow()
    val renderer: MapRenderer get() = renderers.value
    private val mutableCamera = MutableStateFlow<MapCameraSnapshot?>(null)
    internal val camera = mutableCamera.asStateFlow()
    internal var rendererConfig: MapConfig? = null
        private set
    private var rendererLayers = emptyList<TileLayer>()
    private val recovery = RendererRetryBudget()
    private var rendererStopped = false
    private var packageId: PackageId? = null
    private var opening: Job? = null
    private var observation: Job? = null
    private var opened: OpenedPackage? = null
    internal var generation = 0
        private set
    private var pyramid: TilePyramid? = null
    private var viewport = MapViewport()
    private var pendingLocation: GeographicCoordinate? = null
    private var pendingLocationZoomScale: Double? = null
    private var locationRequestId = Long.MIN_VALUE
    private var vectorFocused = false

    fun openActivityMap(force: Boolean = false) {
        if (state.value.vectorOnly && !force) return
        resetScene()
        opened = null
        packageId = null
        observation?.cancel()
        val previous = opening
        previous?.cancel()
        cancelLocationMove()
        vectorFocused = false
        val next = TilePyramid(ZoomRange(0, 18))
        pyramid = next
        viewport = MapViewport()
        mutableState.value = ViewerState(loading = false, annotationPyramid = next, vectorOnly = true)
        setScene(MapConfig(next, maxScale = 262_144.0), emptyList())
        opening = viewModelScope.launch { previous?.join(); runRenderers() }
    }

    internal fun focusActivityPreview(lines: List<TrackLine>) {
        if (!state.value.vectorOnly || vectorFocused || renderer.camera.value == null) return
        val coordinates = lines.flatMap { line -> line.points.map { GeographicCoordinate(it.latitude, it.longitude) } }
        if (coordinates.size == 1) centerLocation(coordinates.single())
        else if (fitCoordinates(coordinates)) vectorFocused = true
    }

    fun fitCoordinates(coordinates: List<GeographicCoordinate>): Boolean {
        val camera = renderer.camera.value ?: return false
        val points = coordinates.mapNotNull(camera.pyramid::positionOf)
        if (points.isEmpty()) return false
        cancelLocationMove()
        renderer.controller.moveTo(camera.session, locationRequestId++, camera.fitRoute(points))
        return true
    }

    fun toggleImmersive() { mutableState.update { it.copy(immersive = !it.immersive) } }

    fun centerLocation(coordinate: GeographicCoordinate) {
        cancelLocationMove()
        if (state.value.vectorOnly) {
            if (WebMercator.normalized(coordinate) == null) return
            pendingLocation = coordinate
            pendingLocationZoomScale = renderer.camera.value?.let {
                if (it.viewport.scale <= 1.0) 8192.0 else it.viewport.scale * it.fitScale * 2.0.pow(it.pyramid.levels.max)
            } ?: 8192.0
            applyPendingLocation()
            return
        }
        val layer = state.value.manifest?.layers?.firstOrNull() ?: return
        val region = WebMercator.splitBounds(layer.bounds).orEmpty().indexOfFirst { bounds ->
            coordinate.latitude in bounds.south..bounds.north && coordinate.longitude in bounds.west..bounds.east
        }
        if (region < 0) {
            channel.trySend(Res.string.location_outside_map)
            return
        }
        pendingLocation = coordinate
        pendingLocationZoomScale = renderer.camera.value?.let {
            it.viewport.scale * it.fitScale * 2.0.pow(it.pyramid.levels.max)
        }
        if (region != state.value.region) selectRegion(region)
        else applyPendingLocation()
    }

    private var activityMove: kotlinx.coroutines.Job? = null
    fun followActivityLocation(coordinate: GeographicCoordinate, force: Boolean = false) {
        val camera = renderer.camera.value ?: return
        val point = camera.pyramid.positionOf(coordinate) ?: return
        val target = camera.followCenter(point, force) ?: return
        activityMove?.cancel()
        val start = camera.viewport.center
        val owner = renderer
        activityMove = viewModelScope.launch {
            repeat(12) { index ->
                if (owner !== renderer || owner.camera.value?.session != camera.session) return@launch
                val t = (index + 1) / 12.0
                val eased = t * t * (3 - 2 * t)
                owner.controller.moveTo(camera.session, locationRequestId++, camera.viewport.copy(center =
                    MapPoint(start.x + (target.x - start.x) * eased, start.y + (target.y - start.y) * eased)))
                kotlinx.coroutines.delay(25)
            }
        }
    }

    internal fun locationCameraResult(result: CameraMoveResult) {
        if (result.requestId < 0 && result.outcome == CameraMoveOutcome.REJECTED) {
            channel.trySend(Res.string.location_center_failed)
        }
    }

    private var northMove: Job? = null

    fun cancelLocationMove() {
        northMove?.cancel()
        activityMove?.cancel()
        activityMove = null
        pendingLocation = null
        pendingLocationZoomScale = null
        if (state.value.vectorOnly) vectorFocused = true
    }

    internal suspend fun resetNorth(locked: Boolean) = coroutineScope {
        val owner = renderer
        val start = owner.camera.value ?: return@coroutineScope
        if (start.viewport.rotation == 0.0 || start.generation != generation) return@coroutineScope
        northMove?.cancel()
        if (!locked) northMove = coroutineContext.job
        animate(0f, 1f, animationSpec = tween(240)) { fraction, _ ->
            val current = owner.camera.value
            if (owner === renderer && current?.session == start.session && current.generation == start.generation) {
                val angle = northRotation(start.viewport.rotation, fraction.toDouble())
                owner.controller.moveTo(start.session, locationRequestId++, current.viewport.copy(rotation = angle))
            }
        }
    }

    private fun applyPendingLocation() {
        val coordinate = pendingLocation ?: return
        val camera = renderer.camera.value?.takeIf { it.generation == generation } ?: return
        val point = camera.pyramid.positionOf(coordinate) ?: return
        val scale = pendingLocationZoomScale?.let {
            (it / (camera.fitScale * 2.0.pow(camera.pyramid.levels.max))).coerceIn(camera.minScale, camera.maxScale)
        } ?: camera.viewport.scale
        cancelLocationMove()
        renderer.controller.moveTo(camera.session, locationRequestId++, camera.viewport.copy(center = point, scale = scale))
    }

    init {
        viewModelScope.launch {
            renderers.collectLatest { owner ->
                owner.camera.collect { snapshot ->
                    if (owner === renderer && (snapshot == null || snapshot.generation == generation)) {
                        mutableCamera.value = snapshot
                        if (snapshot != null) viewport = snapshot.viewport
                        applyPendingLocation()
                    }
                }
            }
        }
        viewModelScope.launch {
            renderers.collectLatest { owner -> owner.events.collect { handleEvent(owner, it) } }
        }
    }

    internal fun handleEvent(owner: MapRenderer, tagged: MapRendererEvent) {
        if (rendererStopped || owner !== renderer || tagged.generation != generation) return
        if (tagged.event is MapEvent.Tap || tagged.event is MapEvent.ViewportChanged) {
            pyramid?.let { annotationChannel.trySend(QueuedAnnotation(owner, it, tagged)) }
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

    fun open(id: PackageId) {
        if (packageId == id) return
        packageId = id
        cancelLocationMove()
        pyramid = null
        viewport = MapViewport()
        mutableState.value = ViewerState()
        observation?.cancel()
        observation = viewModelScope.launch {
            packages.observe(id).collect { result ->
                when (result) {
                    is PackageResult.Success -> mutableState.update { it.copy(summary = result.value) }
                    is PackageResult.Failure -> mutableState.update { it.copy(error = failureText(result.reason), loading = false) }
                }
            }
        }
        reopenPackage()
    }

    fun retry() {
        if (rendererStopped) {
            recovery.reset()
            restartRenderer()
        } else if (state.value.vectorOnly) openActivityMap(force = true)
        else reopenPackage()
    }

    private fun reopenPackage() {
        val id = packageId ?: return
        val previous = opening
        previous?.cancel()
        opened = null
        resetScene()
        mutableState.update { it.copy(loading = true, error = null, tileWarning = null) }
        opening = viewModelScope.launch {
            previous?.join()
            var session: OpenedPackage? = null
            try {
                when (val result = packages.open(id)) {
                    is PackageResult.Failure -> mutableState.update { it.copy(loading = false, error = failureText(result.reason)) }
                    is PackageResult.Success -> {
                        session = result.value
                        opened = session
                        val manifest = session.manifest
                        val layer = manifest.layers.firstOrNull()
                        if (layer == null) {
                            mutableState.update { it.copy(loading = false, error = Res.string.viewer_empty) }
                            return@launch
                        }
                        if (!alignedLayers(manifest.layers)) {
                            mutableState.update { it.copy(loading = false, error = Res.string.layer_alignment_error) }
                            return@launch
                        }
                        val levels = layer.zoomLevels.ifEmpty { (layer.zoomRange.min..layer.zoomRange.max).toSet() }.sorted()
                        val regions = WebMercator.splitBounds(layer.bounds).orEmpty()
                        mutableState.update { it.copy(manifest = manifest, levels = levels, regionCount = regions.size) }
                        configure(state.value.selectedLevel?.takeIf { it in levels })
                        runRenderers()
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutableState.update { it.copy(loading = false, error = Res.string.viewer_open_error) } }
            finally {
                withContext(NonCancellable) {
                    if (opened === session) opened = null
                    try { session?.close() }
                    catch (_: Exception) { channel.trySend(Res.string.viewer_close_error) }
                }
            }
        }
    }

    fun selectLevel(level: Int?) {
        if (level != null && level !in state.value.levels) return
        if (level == state.value.selectedLevel && state.value.error == null) return
        configure(level)
    }

    fun selectRegion(region: Int) {
        if (region !in 0 until state.value.regionCount || region == state.value.region) return
        mutableState.update { it.copy(region = region) }
        pyramid = null
        configure(state.value.selectedLevel)
    }

    private suspend fun runRenderers() {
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

    private fun retireContent(clear: Boolean = true) {
        activityMove?.cancel()
        generation++
        mutableCamera.value = null
        if (clear) renderer.clearContent()
    }

    private fun resetScene() {
        retireContent()
        if (rendererStopped) renderers.value = MapRenderer()
        rendererConfig = null
        rendererLayers = emptyList()
        rendererStopped = false
        recovery.reset()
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

    private fun configure(level: Int?) {
        val session = opened ?: return
        val manifest = state.value.manifest ?: return
        val layers = if (state.value.layersVisible) state.value.layerDraft else manifest.layers.sortedBy { it.renderOrder }
        if (!alignedLayers(layers)) {
            mutableState.update { it.copy(loading = false, error = Res.string.layer_alignment_error) }
            return
        }
        val layer = manifest.layers.first()
        val region = state.value.region
        val coverage = offlineCoverage(layer, layers.supportsVectorDetail())
        val automatic = coverage?.mirPyramid(region = region)
        val selected = if (level == null && automatic == null) state.value.levels.firstOrNull() else level
        val next = if (selected == null) automatic else coverage?.mirPyramid(selected, region)
        if (next == null) {
            resetScene()
            mutableState.update { it.copy(loading = false, error = Res.string.viewer_render_error) }
            return
        }
        val previous = pyramid
        val latest = renderer.camera.value?.takeIf { it.generation == generation && it.pyramid == previous }
        val minimumScale = if (selected == null) 1.0 else next.explicitMinimumScale()
        val initial = when {
            previous == null -> offlineInitialViewport(layer, region, next, minimumScale)
            previous == next && rendererConfig?.minScale == minimumScale -> latest?.viewport ?: viewport
            latest != null -> next.offlineRendererViewport(latest, minimumScale)
            else -> next.retainOfflineViewport(previous, viewport, minimumScale)
        }
        if (rendererStopped) resetScene() else retireContent(clear = false)
        pyramid = next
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
        setScene(config, layers.map { item ->
            TileLayer(item.id.value, TileSourceFactory {
                when (val result = session.openTiles(item.id)) {
                    is PackageResult.Success -> if (item.isDownloadedVector && selected == null) {
                        VectorDetailSource(result.value, requireNotNull(coverage).levels.last())
                    } else result.value
                    is PackageResult.Failure -> error("Cannot open local tile source")
                }
            }, item.opacity.toFloat(), visible = item.visible)
        })
        if (layers.none { it.visible && it.opacity > 0 }) mutableState.update { it.copy(loading = false) }
    }

    fun showReliefSettings() {
        if (state.value.busy || state.value.manifest?.elevation == null) return
        dismissLayers()
        mutableState.update { it.copy(reliefDialogVisible = true) }
    }

    fun dismissReliefSettings() { mutableState.update { it.copy(reliefDialogVisible = false) } }

    fun refreshRelief() {
        mutableState.update { it.copy(layersVisible = false, layerDraft = emptyList()) }
        reopenPackage()
    }

    fun showLayers() {
        val manifest = state.value.manifest ?: return
        mutableState.update { it.copy(layersVisible = true, layerDraft = manifest.layers.sortedBy { layer -> layer.renderOrder }) }
    }

    fun layerAppearance(id: LayerId, visible: Boolean, opacity: Double) {
        if (state.value.busy || !opacity.isFinite() || opacity !in 0.0..1.0) return
        mutableState.update { it.copy(layerDraft = it.layerDraft.map { layer ->
            if (layer.id == id) layer.copy(visible = visible, opacity = opacity) else layer
        }) }
    }

    fun previewLayers() { configure(state.value.selectedLevel) }

    fun moveLayer(id: LayerId, offset: Int) {
        if (state.value.busy) return
        val layers = state.value.layerDraft.toMutableList()
        val index = layers.indexOfFirst { it.id == id }
        if (index < 0 || index + offset !in layers.indices) return
        val layer = layers.removeAt(index)
        layers.add(index + offset, layer)
        mutableState.update { it.copy(layerDraft = layers) }
        previewLayers()
    }

    fun dismissLayers() {
        if (state.value.busy) return
        mutableState.update { it.copy(layersVisible = false, layerDraft = emptyList()) }
        configure(state.value.selectedLevel)
    }

    fun saveLayers() {
        val id = packageId ?: return
        if (state.value.busy) return
        val layers = state.value.layerDraft.mapIndexed { index, layer -> layer.copy(renderOrder = index) }
        if (!alignedLayers(layers)) { channel.trySend(Res.string.layer_alignment_error); return }
        mutableState.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                when (packages.setLayerPresentation(id, layers.map { LayerPresentation(it.id, it.visible, it.opacity, it.renderOrder) })) {
                    is PackageResult.Success -> {
                        val byId = layers.associateBy { it.id }
                        mutableState.update { current -> current.copy(layersVisible = false, layerDraft = emptyList(),
                            manifest = current.manifest?.let { manifest -> manifest.copy(layers = manifest.layers.map { byId.getValue(it.id) }) }) }
                        configure(state.value.selectedLevel)
                    }
                    is PackageResult.Failure -> channel.send(Res.string.viewer_save_error)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { channel.send(Res.string.viewer_save_error) }
            finally { mutableState.update { it.copy(busy = false) } }
        }
    }

    fun openLink(url: String, open: (String) -> Unit) {
        try { open(url) }
        catch (_: Exception) { channel.trySend(Res.string.viewer_link_error) }
    }

    fun showAttribution(show: Boolean) { mutableState.update { it.copy(attributionVisible = show) } }
    fun showDetails(show: Boolean) { mutableState.update { it.copy(details = show) } }
    fun favourite() = change { packages.setFavourite(it, !(state.value.summary?.favourite ?: false)) }
    fun avatar(value: MapAvatar) = change { packages.setAvatar(it, value) }

    private fun change(action: suspend (PackageId) -> PackageResult<Unit>) {
        val id = packageId ?: return
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true) }
        viewModelScope.launch {
            try { if (action(id) is PackageResult.Failure) channel.send(Res.string.viewer_save_error) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { channel.send(Res.string.viewer_save_error) }
            finally { mutableState.update { it.copy(busy = false) } }
        }
    }
}

private fun failureText(failure: PackageFailure): StringResource = when (failure) {
    PackageFailure.NotFound -> Res.string.viewer_not_found
    PackageFailure.NotReady -> Res.string.viewer_not_ready
    PackageFailure.CorruptData -> Res.string.viewer_corrupt
    is PackageFailure.UnsupportedVersion, PackageFailure.UnsupportedContent, PackageFailure.UnsupportedCoordinateSystem -> Res.string.viewer_unsupported
    else -> Res.string.viewer_open_error
}
