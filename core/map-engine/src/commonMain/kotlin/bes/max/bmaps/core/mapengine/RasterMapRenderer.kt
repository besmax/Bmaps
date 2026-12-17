/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Rect
import androidx.compose.animation.core.tween
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ovh.plrapps.mapcompose.api.*
import ovh.plrapps.mapcompose.ui.layout.Forced
import ovh.plrapps.mapcompose.ui.state.MapState
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal data class MirPresentation(
    val camera: MapCameraSnapshot,
    val frame: MirGraphicsFrame,
    val interactions: MapInteractions,
    val move: (MapViewport) -> Unit,
    val tap: (MapPoint) -> Unit,
    val unavailable: () -> Unit,
)

internal data class RasterRendererState(val engine: MapState? = null, val mir: MirPresentation? = null)
data class RasterRendererEvent(val generation: Int, val event: MapEvent)

internal class MirTileTransition(private val clock: TimeSource = TimeSource.Monotonic) {
    private var displayed: MirTileFrame? = null
    private var zoomCenter: MapPoint? = null
    private var panStarted: TimeMark? = null

    fun frame(update: MirTileFrame, snapshot: MapCameraSnapshot): MirGraphicsFrame {
        val current = update.at(snapshot)
        val previous = displayed
        if (update.pending && previous != null && previous.frame.draws.isNotEmpty()) {
            val zooming = previous.camera.viewport.scale != update.camera.viewport.scale
            if (zooming || current.draws.isEmpty()) {
                val fallback = previous.at(snapshot)
                val coverage = fallback.visibleTileArea()
                if (zooming) {
                    if (zoomCenter == null) zoomCenter = update.camera.viewport.center
                    if (zoomCenter != update.camera.viewport.center && panStarted == null) panStarted = clock.markNow()
                }
                // A moving viewport can keep requesting new tiles indefinitely. Start the grace
                // period once per transition so repeated pans cannot postpone progressive updates.
                val graceExpired = panStarted?.elapsedNow()?.let { it >= 500.milliseconds } == true
                val newCoverage = current.visibleTileArea()
                if (coverage > 0 && (newCoverage == 0.0 || (!graceExpired && coverage >= newCoverage))) {
                    return fallback
                }
            }
        }
        zoomCenter = null
        panStarted = null
        displayed = update
        return current
    }

    private fun MirTileFrame.at(snapshot: MapCameraSnapshot): MirGraphicsFrame =
        if (camera.visibleWindow == snapshot.visibleWindow) frame else frame.reproject(camera.visibleWindow, snapshot.visibleWindow)

    private fun MirGraphicsFrame.visibleTileArea(): Double {
        // A plan uses a single tile grid. Layers repeat rectangles, and distinct tile interiors are disjoint.
        val footprints = mutableSetOf<Rect>()
        for (draw in draws) {
            val xy = draw.xy
            val left = maxOf(0f, xy[0])
            val right = minOf(width.toFloat(), xy[2])
            val top = maxOf(0f, xy[1])
            val bottom = minOf(height.toFloat(), xy[5])
            if (right > left && bottom > top) footprints.add(Rect(left, top, right, bottom))
        }
        return footprints.sumOf { it.width.toDouble() * it.height }
    }
}

class RasterMapRenderer(requestMir: Boolean = mirRequested) {
    val usesMir: Boolean = useMir(mirRequested, requestMir)

    private data class Content(val generation: Int, val config: RasterMapConfig, val layers: List<RasterLayer>)
    private val content = MutableStateFlow<Content?>(null)
    internal val mirContentGeneration: Flow<Int?> = content.map { it?.generation }.distinctUntilChanged()
    private val size = MutableStateFlow(IntSize.Zero)
    private val mutableState = MutableStateFlow(RasterRendererState())
    internal val state = mutableState.asStateFlow()
    internal val calloutTouchBounds = mutableMapOf<String, Rect>()
    private val mutableCamera = MutableStateFlow<MapCameraSnapshot?>(null)
    val camera = mutableCamera.asStateFlow()
    private val eventChannel = Channel<RasterRendererEvent>(64, BufferOverflow.DROP_OLDEST)
    val events = eventChannel.receiveAsFlow()
    val controller = RasterMapController()
    private val runner = Mutex()
    private var retainedContent: Content? = null
    private var retainedViewport = MapViewport()
    private var sessionCounter = 0L

    fun setContent(generation: Int, config: RasterMapConfig, layers: List<RasterLayer>) {
        require(layers.map { it.id }.distinct().size == layers.size)
        content.value = Content(generation, config, layers)
        mutableCamera.value = null
        controller.cancelMove()
    }

    fun clearContent() { content.value = null; mutableCamera.value = null; controller.cancelMove() }
    internal fun resize(value: IntSize) {
        if (value.width > 0 && value.height > 0) size.value = value
    }

    suspend fun run() {
        if (usesMir) runMir() else runLegacy()
    }

    internal suspend fun runMir() = runner.withLock {
        combine(content, size) { scene, bounds -> scene to bounds }.collectLatest { (scene, bounds) ->
            if (scene == null) {
                retainedContent = null
            } else if (bounds.width > 0 && bounds.height > 0) {
                if (retainedContent !== scene) {
                    retainedContent = scene
                    retainedViewport = scene.config.initialViewport
                }
                mirSession(scene, bounds)
            }
        }
    }

    private suspend fun mirSession(scene: Content, bounds: IntSize) = coroutineScope {
        val session = ++sessionCounter
        val config = scene.config
        val viewport = MutableStateFlow(retainedViewport)
        var closed = false
        fun active() = !closed && content.value === scene && session == sessionCounter && isActive
        fun emit(event: MapEvent) {
            if (active()) eventChannel.trySend(RasterRendererEvent(scene.generation, event))
        }
        fun camera(value: MapViewport) = mirCamera(session, scene.generation, config, bounds, value)
        fun move(value: MapViewport) {
            if (!active()) return
            val next = camera(value)
            retainedViewport = next.viewport
            viewport.value = next.viewport
            mutableCamera.value = next
            emit(MapEvent.ViewportChanged(next.viewport, next.visibleWindow))
        }
        var tiles: RasterTileSession? = null
        try {
            val layers = scene.layers.filter { it.visible && it.opacity > 0f }
            val sourceSession = RasterTileSession.open(config.pyramid, layers, ::emit)
            tiles = sourceSession
            move(retainedViewport)
            coroutineScope {
                val commands = launch {
                    controller.commands.collectLatest { command ->
                        if (!controller.isCurrent(command)) return@collectLatest
                        val current = camera(viewport.value)
                        val target = when (command) {
                            is CameraCommand.Cancel -> null
                            is CameraCommand.Zoom -> current.viewport.copy(scale = current.viewport.scale * command.factor)
                            is CameraCommand.Move -> command.viewport.takeIf { session == command.session }
                        }?.let { cameraDestination(current, it) }
                        if (target == null || !active()) {
                            controller.finish(command, CameraMoveOutcome.REJECTED)
                        } else {
                            move(target)
                            controller.finish(command, CameraMoveOutcome.COMPLETED, camera(target))
                        }
                    }
                }
                val transition = MirTileTransition()
                fun publish(update: MirTileFrame) {
                    if (!active()) return
                    val latest = viewport.value
                    val snapshot = if (update.camera.viewport == latest) update.camera else camera(latest)
                    val frame = transition.frame(update, snapshot)
                    mutableState.value = RasterRendererState(mir = MirPresentation(
                        snapshot, frame, config.interactions, ::move,
                        { emit(MapEvent.Tap(it)) },
                        { emit(MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)) },
                    ))
                }
                try {
                    if (layers.isEmpty()) {
                        val frame = MirGraphicsFrame(bounds.width, bounds.height, emptyList())
                        viewport.collect { publish(MirTileFrame(camera(it), frame, pending = false)) }
                    } else {
                        val frames = MirTileFrames(sourceSession, layers, ::decodeMirPixels, config.availableLevels)
                        frames.loadRefined(viewport.map(::camera)).collect { publish(it) }
                    }
                } finally {
                    commands.cancel()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emit(MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION))
        } finally {
            closed = true
            mutableState.value = RasterRendererState()
            controller.retire(session)
            if (mutableCamera.value?.session == session) mutableCamera.value = null
            tiles?.close()
        }
    }

    private suspend fun runLegacy() = runner.withLock {
        combine(content, size) { content, size -> content to size }.collectLatest { (content, size) ->
            if (content != null && size.width > 0 && size.height > 0) {
                if (retainedContent != content) {
                    retainedContent = content
                    retainedViewport = content.config.initialViewport
                }
                renderSession(content, size)
            }
        }
    }

    private suspend fun renderSession(content: Content, size: IntSize): Unit = coroutineScope {
        val config = content.config
        val layers = content.layers.filter { it.visible && it.opacity > 0f }
        fun emit(event: MapEvent) { eventChannel.trySend(RasterRendererEvent(content.generation, event)) }
        val dimensions = config.pyramid.engineSize()
        if (dimensions == null) {
            emit(MapEvent.Unavailable(MapUnavailableReason.PYRAMID_DIMENSIONS))
            return@coroutineScope
        }
        val (width, height) = dimensions
        val fit = min(size.width.toDouble() / width, size.height.toDouble() / height)
        val safeMax = (Int.MAX_VALUE.toDouble() - max(size.width, size.height)) / max(width, height)
        val requestedMax =
            config.maxScale?.times(fit) ?: min(max(2.0, config.minScale * fit), safeMax)
        if (requestedMax > safeMax || retainedViewport.scale * fit > safeMax || config.minScale * fit > requestedMax) {
            emit(MapEvent.Unavailable(MapUnavailableReason.VIEWPORT_PRECISION))
            return@coroutineScope
        }
        var state: MapState? = null
        val rendererSession = ++sessionCounter
        var tiles: RasterTileSession? = null
        try {
            tiles = RasterTileSession.open(config.pyramid, layers, { emit(it) })
            val session = tiles
            state = MapState(
                config.pyramid.levels.max - config.pyramid.levels.min + 1,
                width, height, config.pyramid.tileSize, workerCount = 8
            ) {
                minimumScaleMode(Forced(config.minScale * fit))
                maxScale(requestedMax)
                scale(retainedViewport.scale * fit)
                scroll(retainedViewport.center.x, retainedViewport.center.y)
                preloadingPadding(0)
            }
            val map = state
            map.disableRotation()
            if (!config.interactions.pan) map.disableScrolling()
            if (!config.interactions.zoom) map.disableZooming()
            map.onTap { x, y -> emit(MapEvent.Tap(MapPoint(x, y))) }
            fun snapshot(): MapCameraSnapshot = MapCameraSnapshot(
                rendererSession, config.pyramid, MapViewport(MapPoint(map.centroidX, map.centroidY), map.scale / fit),
                MapWindow(
                    map.centroidX - size.width / (2.0 * width * map.scale),
                    map.centroidY - size.height / (2.0 * height * map.scale),
                    map.centroidX + size.width / (2.0 * width * map.scale),
                    map.centroidY + size.height / (2.0 * height * map.scale),
                ), size, fit, requestedMax / fit, config.minScale, config.interactions.zoom, content.generation,
            )
            map.setStateChangeListener {
                val center = MapPoint(centroidX, centroidY)
                if (center.isValid && scale.isFinite() && scale > 0) {
                    retainedViewport = MapViewport(center, scale / fit)
                    mutableCamera.value = snapshot()
                    emit(
                        MapEvent.ViewportChanged(
                            retainedViewport, MapWindow(
                                center.x - size.width / (2.0 * width * scale),
                                center.y - size.height / (2.0 * height * scale),
                                center.x + size.width / (2.0 * width * scale),
                                center.y + size.height / (2.0 * height * scale)
                            )
                        )
                    )
                }
            }
            // MapCompose requires a decoded bottom tile and ignores its opacity.
            val background = withContext(Dispatchers.Default) { transparentTile(config.pyramid.tileSize) }
            map.addLayer({ _, _, _ -> kotlinx.io.Buffer().apply { write(background) } }, 1f)
            layers.forEach { layer ->
                map.addLayer(
                    { row, col, level -> session.stream(layer.id, row, col, level) },
                    layer.opacity
                )
            }
            mutableState.value = RasterRendererState(map)
            mutableCamera.value = snapshot()
            controller.let { controls ->
                launch {
                    controls.commands.collectLatest { command ->
                        if (!controls.isCurrent(command)) return@collectLatest
                        try {
                            val current = snapshot()
                            val requested = when (command) {
                                is CameraCommand.Cancel -> return@collectLatest
                                is CameraCommand.Zoom -> current.viewport.copy(scale = current.viewport.scale * command.factor)
                                is CameraCommand.Move -> {
                                    if (command.session != rendererSession) {
                                        controls.finish(command, CameraMoveOutcome.REJECTED)
                                        return@collectLatest
                                    }
                                    command.viewport
                                }
                            }
                            val destination = cameraDestination(current, requested)
                            if (destination == null) {
                                controls.finish(command, CameraMoveOutcome.REJECTED)
                                return@collectLatest
                            }
                            map.scrollTo(destination.center.x, destination.center.y,
                                destScale = destination.scale * fit, animationSpec = tween(300))
                            // MapCompose starts the animation asynchronously. Wait for it to
                            // settle before reporting the camera used to render the overlays.
                            if (command is CameraCommand.Move) delay(340)
                            if (!controls.isCurrent(command)) return@collectLatest
                            val actual = snapshot()
                            mutableCamera.value = actual
                            controls.finish(command, CameraMoveOutcome.COMPLETED, actual)
                        } catch (cancelled: CancellationException) {
                            controls.finish(command, CameraMoveOutcome.CANCELLED)
                            throw cancelled
                        } catch (_: Exception) {
                            controls.finish(command, CameraMoveOutcome.REJECTED)
                        }
                    }
                }
            }
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emit(MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION))
        } finally {
            mutableState.value = RasterRendererState()
            controller.retire(rendererSession)
            if (mutableCamera.value?.session == rendererSession) mutableCamera.value = null
            withContext(NonCancellable) {
                try {
                    state?.shutdownAndJoin()
                } finally {
                    tiles?.close()
                }
            }
        }
    }
}

// MapComposeMP 1.1.3 closes its dispatcher without joining the jobs that still use it.
@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
private suspend fun MapState.shutdownAndJoin() {
    scope.coroutineContext.job.cancelAndJoin()
    shutdown()
}
