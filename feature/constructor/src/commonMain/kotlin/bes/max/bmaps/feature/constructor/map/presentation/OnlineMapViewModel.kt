/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation

import bes.max.bmaps.feature.constructor.map.fixture.openFixtureTileSource
import bmaps.feature.constructor.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.providers.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MapChoice(val provider: TileProvider, val style: TileStyle) {
    val id get() = ProviderStyleId(provider.id, style.id)
    val unavailableReason: StringResource? get() = when (id.onlineMapAvailability()) {
        OnlineMapAvailability.AVAILABLE, OnlineMapAvailability.ACCOUNT_KEY_REQUIRED -> null
        OnlineMapAvailability.PROVIDER_PERMISSION_REQUIRED -> Res.string.provider_permission_required
        OnlineMapAvailability.ESRI_LICENSE_REQUIRED -> Res.string.arcgis_unavailable
        OnlineMapAvailability.YANDEX_INTEGRATION_REQUIRED -> Res.string.yandex_unavailable
    }
}

data class OnlineMapSession(val generation: Int, val config: RasterMapConfig, val layers: List<RasterLayer>)
data class OnlineMapState(
    val choices: List<MapChoice> = emptyList(),
    val selected: MapChoice? = null,
    val session: OnlineMapSession? = null,
    val fixture: Boolean = false,
    val loading: Boolean = true,
    val sourceMenuExpanded: Boolean = false,
    val linkError: Boolean = false,
    val visibleWindow: MapWindow? = null,
    val error: StringResource? = null,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class OnlineMapViewModel(private val providers: ProviderRepository, private val sources: OnlineSourceOpener) : ViewModel() {
    private val mutableState = MutableStateFlow(OnlineMapState())
    val state = mutableState.asStateFlow()
    private val channel = Channel<StringResource>(Channel.BUFFERED)
    val events = channel.receiveAsFlow()
    private var generation = 0
    private var failedOpenGeneration: Int? = null
    private var viewport: MapViewport? = null
    private var initialLocationPending = true
    private var locationRequestId = Long.MIN_VALUE
    private var requestedLocation: GeographicCoordinate? = null
    private var requestedLocationZoom: Int? = null

    fun requestLocationCenter(coordinate: GeographicCoordinate) {
        requestedLocationZoom = if (initialLocationPending) 13 else null
        initialLocationPending = false
        requestedLocation = coordinate
        applyRequestedLocation()
    }

    private fun applyRequestedLocation() {
        val coordinate = requestedLocation ?: return
        if (centerLocation(coordinate, requestedLocationZoom)) cancelLocationCenter()
    }

    fun cancelLocationCenter() { requestedLocation = null; requestedLocationZoom = null }
    fun interacted() { initialLocationPending = false; cancelLocationCenter() }

    fun focusInitially(coordinate: GeographicCoordinate, accuracyMeters: Double) {
        if (!initialLocationPending || !accuracyMeters.isFinite() || accuracyMeters < 0) return
        if (centerLocation(coordinate, zoom = 13)) initialLocationPending = false
    }

    fun centerLocation(coordinate: GeographicCoordinate, zoom: Int? = null): Boolean {
        val choice = state.value.selected ?: return false
        val session = state.value.session ?: return false
        val camera = renderer.camera.value?.takeIf { it.generation == session.generation } ?: return false
        val worldCenter = WebMercator.normalized(coordinate) ?: run {
            cancelLocationCenter()
            channel.trySend(Res.string.location_center_failed)
            return false
        }
        val levelLimits = choice.provider.configFor(choice.style).levelLimits
        val targetZoom = zoom?.let { it.coerceIn(levelLimits.levelMin, levelLimits.levelMax ?: it) }
        val scale = targetZoom?.let(camera::scaleAtZoom) ?: camera.viewport.scale
        val worldScale = camera.pyramid.worldViewport(camera.viewport.copy(scale = scale)).scale
        val world = MapViewport(worldCenter, worldScale, camera.viewport.rotation)
        val desired = rasterConfig(choice.provider.configFor(choice.style), world, session.config.pyramid, mir = renderer.usesMir) ?: run {
            cancelLocationCenter()
            channel.trySend(Res.string.location_center_failed)
            return false
        }
        viewport = world
        if (desired.pyramid != session.config.pyramid) start(choice)
        else renderer.controller.moveTo(camera.session, locationRequestId++, desired.initialViewport)
        return true
    }

    private val renderers = MutableStateFlow(RasterMapRenderer())
    val activeRenderer = renderers.asStateFlow()
    val renderer get() = activeRenderer.value

    init {
        viewModelScope.launch {
            renderers.collectLatest { owner -> runRenderer(owner) }
        }
        loadChoices()
    }

    private suspend fun runRenderer(owner: RasterMapRenderer) = coroutineScope {
        launch { owner.camera.collect { if (owner === renderer) applyRequestedLocation() } }
        launch {
            owner.controller.results.collect {
                if (owner === renderer && it.session == owner.camera.value?.session &&
                    it.requestId < 0 && it.outcome == CameraMoveOutcome.REJECTED
                ) channel.trySend(Res.string.location_center_failed)
            }
        }
        launch { owner.events.collect { if (owner === renderer) onEvent(it.generation, it.event) } }
        owner.run()
    }

    fun sourceMenu(expanded: Boolean) { mutableState.update { it.copy(sourceMenuExpanded = expanded) } }
    fun linkFailed() { mutableState.update { it.copy(linkError = true) } }
    fun display(provider: String, style: String, fixture: Boolean) {
        val choice = state.value.choices.find { it.provider.id.value == provider && it.style.id.value == style } ?: return
        if (choice == state.value.selected && fixture == state.value.fixture) return
        if (fixture) cancelLocationCenter()
        start(choice, fixture)
    }

    private fun loadChoices() = viewModelScope.launch {
        try {
            val choices = providers.list().flatMap { provider -> provider.styles.map { MapChoice(provider, it) } }
            mutableState.update { it.copy(choices = choices, loading = false) }
            choices.firstOrNull()?.let(::select)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { mutableState.update { it.copy(loading = false, error = Res.string.map_sources_unavailable) } }
    }

    fun select(choice: MapChoice) {
        if (choice !in state.value.choices) return
        mutableState.update { it.copy(sourceMenuExpanded = false, linkError = false, visibleWindow = null) }
        start(choice)
    }

    fun retry() {
        val choice = state.value.selected
        if (choice == null) loadChoices() else start(choice)
    }

    private fun start(choice: MapChoice, fixture: Boolean = state.value.fixture, fallback: Boolean = false) {
        val token = ++generation
        val previous = if (fallback || choice != state.value.selected) null else state.value.session?.config?.pyramid
        val config = rasterConfig(choice.provider.configFor(choice.style), viewport, previous, mir = renderer.usesMir && !fallback)
        val reason = choice.unavailableReason ?: if (config == null) Res.string.unsupported_source_configuration else null
        if (reason != null) {
            mutableState.update {
                it.copy(selected = choice, fixture = fixture, session = null, loading = false, error = reason, visibleWindow = null)
            }
            renderer.clearContent()
            return
        }
        val layer = mapLayer(choice, fixture, token)
        val session = OnlineMapSession(token, checkNotNull(config), listOf(layer))
        if (fallback) {
            renderer.clearContent()
            renderers.value = RasterMapRenderer(requestMir = false)
        }
        mutableState.update {
            it.copy(selected = choice, fixture = fixture, session = session, loading = true, error = null, visibleWindow = null)
        }
        renderer.setContent(token, session.config, session.layers)
    }

    private fun mapLayer(choice: MapChoice, fixture: Boolean, token: Int): RasterLayer {
        val id = if (fixture) "fixture" else "online:${choice.provider.id.value}:${choice.style.id.value}"
        return RasterLayer(id, TileSourceFactory {
            ensureCurrent(token)
            val source = try {
                if (fixture) openFixtureTileSource() else openOnline(choice, token)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureCurrent(token)
                failedOpenGeneration = token
                throw failure
            }
            try {
                ensureCurrent(token)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { source.close() }
                throw cancelled
            }
            source
        })
    }

    private suspend fun ensureCurrent(token: Int) {
        currentCoroutineContext().ensureActive()
        if (state.value.session?.generation != token) throw CancellationException("Retired map source")
    }

    private suspend fun openOnline(choice: MapChoice, token: Int): TileSource =
        when (val result = sources.open(choice.id)) {
            is OnlineSourceResult.Available -> result.source
            is OnlineSourceResult.Failed -> {
                ensureCurrent(token)
                val message = when (result.reason) {
                    OnlineSourceFailure.MISSING_CREDENTIAL -> Res.string.provider_key_required
                    OnlineSourceFailure.CREDENTIAL_UNAVAILABLE -> Res.string.provider_saved_key_unavailable
                    else -> Res.string.map_source_open_error
                }
                mutableState.update { if (it.session?.generation == token) it.copy(loading = false, error = message) else it }
                throw IllegalStateException("Online source unavailable")
            }
        }

    fun onEvent(token: Int, event: MapEvent) {
        if (state.value.session?.generation != token) return
        if (event is MapEvent.Unavailable && event.reason == MapUnavailableReason.INITIALIZATION &&
            renderer.usesMir && token != failedOpenGeneration
        ) {
            start(state.value.selected ?: return, fallback = true)
            return
        }
        if (event is MapEvent.ViewportChanged) {
            val session = state.value.session ?: return
            viewport = session.config.pyramid.worldViewport(event.viewport)
            mutableState.update { it.copy(visibleWindow = event.visibleWindow?.let(session.config.pyramid::worldWindow)) }
            val choice = state.value.selected ?: return
            val desired = rasterConfig(choice.provider.configFor(choice.style), viewport, session.config.pyramid, mir = renderer.usesMir)
            if (desired != null && desired.pyramid != session.config.pyramid) start(choice)
            return
        }
        val error = when (event) {
            is MapEvent.TileFailed -> when (event.failure) {
                TileReadFailure.AUTHENTICATION -> Res.string.provider_access_denied
                TileReadFailure.RATE_LIMITED -> Res.string.provider_rate_limited
                TileReadFailure.NETWORK, TileReadFailure.TIMEOUT -> Res.string.tile_connection_error
                else -> Res.string.tile_load_error
            }
            is MapEvent.TileMissing -> Res.string.visible_tile_missing
            is MapEvent.Unavailable -> Res.string.map_display_error
            else -> null
        }
        mutableState.update { it.copy(loading = false, error = it.error ?: error) }
    }
}

internal fun rasterConfig(config: ProviderConfig, viewport: MapViewport? = null, previous: TilePyramid? = null, mir: Boolean = false): RasterMapConfig? = try {
    val matrix = config.tileMatrix
    val levels = config.levelLimits
    require(matrix.coordinateSystem == CoordinateSystemId.WebMercator && matrix.tileWidth == matrix.tileHeight)
    val world = viewport ?: MapViewport(MapPoint(config.initialViewport.scrollX, config.initialViewport.scrollY), config.initialViewport.scale)
    val range = ZoomRange(levels.levelMin, requireNotNull(levels.levelMax))
    val pyramid = if (mir) {
        val coverage = requireNotNull(worldTileCoverage(range, matrix.tileWidth))
        require(range.min in 0..30 && range.max <= 52)
        val side = 1 shl range.min
        TilePyramid(coverage.levels, columns = side, rows = side, tileSize = coverage.tileSize)
    } else requireNotNull(worldTileWindow(range, matrix.tileWidth, world, previous))
    val fraction = pyramid.columns.toDouble() / (1L shl pyramid.levels.min)
    RasterMapConfig(pyramid, pyramid.localViewport(if (mir) world else world.copy(rotation = 0.0)),
        interactions = MapInteractions(rotation = mir),
        minScale = (config.scaleLimits.minScale ?: 1.0) * fraction,
        maxScale = config.scaleLimits.maxScale?.times(fraction))
} catch (_: IllegalArgumentException) { null }
