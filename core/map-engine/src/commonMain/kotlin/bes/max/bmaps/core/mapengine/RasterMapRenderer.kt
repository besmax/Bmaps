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
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ovh.plrapps.mapcompose.api.*
import ovh.plrapps.mapcompose.ui.layout.Forced
import ovh.plrapps.mapcompose.ui.state.MapState
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal fun List<RasterLayer>.drawableLayers() = filter { it.visible && it.opacity > 0f }

internal fun referenceCamera(
    session: Long, generation: Int, config: RasterMapConfig, size: IntSize, center: MapPoint,
    scale: Double, fit: Double, maximum: Double,
): MapCameraSnapshot {
    val (width, height) = requireNotNull(config.pyramid.engineSize())
    val dx = size.width / (2.0 * width * scale)
    val dy = size.height / (2.0 * height * scale)
    return MapCameraSnapshot(
        session, config.pyramid, MapViewport(center, scale / fit),
        MapWindow(center.x - dx, center.y - dy, center.x + dx, center.y + dy),
        size, fit, maximum / fit, config.minScale, config.interactions.zoom, generation,
    )
}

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

internal fun seekDestination(snapshot: MapCameraSnapshot, session: Long, viewport: MapViewport): MapViewport? {
    if (snapshot.session != session) return null
    return cameraDestination(snapshot.copy(zoomEnabled = true), viewport)
}

private const val MIR_BUTTON_ZOOM_NANOS = 240_000_000L
private const val MIR_FALLBACK_FRAME_MILLIS = 16L
private const val NANOS_PER_MILLI = 1_000_000L

/** A replacement button tap inherits the pending target. Other camera input calls [cancel]. */
internal class MirButtonZoom(private val nextFrameNanos: suspend () -> Long) {
    private var target: MapViewport? = null

    fun cancel() {
        target = null
    }

    suspend fun animate(camera: MapCameraSnapshot, factor: Double, move: (MapViewport) -> Unit): Boolean {
        val start = camera.viewport
        val requested = start.copy(scale = (target?.scale ?: start.scale) * factor)
        val destination = cameraDestination(camera, requested)
        target = destination
        if (destination == null) return false
        if (destination == start) {
            target = null
            return true
        }

        val startTime = nextFrameNanos()
        val logScale = ln(start.scale)
        val logDelta = ln(destination.scale) - logScale
        while (target === destination) {
            val now = nextFrameNanos()
            currentCoroutineContext().ensureActive()
            if (target !== destination) return false
            val elapsed = now - startTime
            if (elapsed >= MIR_BUTTON_ZOOM_NANOS) {
                move(destination)
                if (target === destination) target = null
                return true
            }
            if (elapsed > 0) {
                val progress = elapsed.toDouble() / MIR_BUTTON_ZOOM_NANOS
                val eased = progress * progress * (3 - 2 * progress)
                move(start.copy(scale = exp(logScale + eased * logDelta)))
            }
        }
        return false
    }
}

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
    private class FrameClockBinding(val clock: MonotonicFrameClock) {
        val identity = Any()
    }
    private data class FrameTime(val nanos: Long, val clockIdentity: Any?, val suppliedNanos: Long)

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
    private val mutablePresentationCapture = MutableStateFlow<MapPresentationCapture?>(null)
    val presentationCapture = mutablePresentationCapture.asStateFlow()
    private var stoppedPresentationProfile: MapPresentationProfile? = null
    private val runner = Mutex()
    private var retainedContent: Content? = null
    private var retainedViewport = MapViewport()
    private var sessionCounter = 0L
    private val frameClocks = MutableStateFlow<List<FrameClockBinding>>(emptyList())
    private val frameEpoch = TimeSource.Monotonic.markNow()
    private val lastFrameTime = MutableStateFlow(FrameTime(0L, null, 0L))

    /** Starts a new per-pane capture. Supply the display refresh rate when known. UI thread only. */
    fun startPresentationProfiling(refreshRateHz: Double? = null): MapPresentationCapture {
        val capture = MapPresentationCapture(refreshRateHz)
        mutablePresentationCapture.value?.stop()
        stoppedPresentationProfile = null
        mutablePresentationCapture.value = capture
        return capture
    }

    /** Reads the active or most recently stopped capture. UI thread only. */
    fun presentationProfile(): MapPresentationProfile? =
        mutablePresentationCapture.value?.snapshot() ?: stoppedPresentationProfile

    /** Stops sampling for the specified capture and keeps its final snapshot. UI thread only. */
    fun stopPresentationProfiling(capture: MapPresentationCapture? = presentationCapture.value): MapPresentationProfile? {
        if (capture == null) return stoppedPresentationProfile
        if (capture !== presentationCapture.value) return null
        capture.stop()
        stoppedPresentationProfile = capture.snapshot()
        mutablePresentationCapture.value = null
        return stoppedPresentationProfile
    }

    internal fun bindFrameClock(clock: MonotonicFrameClock): () -> Unit {
        val binding = FrameClockBinding(clock)
        frameClocks.update { it + binding }
        return { frameClocks.update { it - binding } }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    internal suspend fun nextFrameNanos(): Long = frameClocks.map { it.lastOrNull() }.distinctUntilChanged()
        .transformLatest { binding ->
            val requestedAfter = lastFrameTime.value.nanos
            val supplied = if (binding == null) {
                delay(MIR_FALLBACK_FRAME_MILLIS)
                0L
            } else {
                binding.clock.withFrameNanos { it }
            }
            emit(recordFrameTime(binding, supplied, requestedAfter))
        }.first()

    private fun recordFrameTime(binding: FrameClockBinding?, supplied: Long, requestedAfter: Long): Long {
        val elapsed = frameEpoch.elapsedNow().inWholeNanoseconds
        val identity = binding?.identity
        return lastFrameTime.updateAndGet { previous ->
            when {
                identity == null -> FrameTime(
                    maxOf(elapsed, previous.nanos, requestedAfter + MIR_FALLBACK_FRAME_MILLIS * NANOS_PER_MILLI), null, 0L,
                )
                previous.clockIdentity !== identity -> FrameTime(maxOf(elapsed, previous.nanos), identity, supplied)
                supplied <= previous.suppliedNanos -> previous
                else -> FrameTime(previous.nanos + (supplied - previous.suppliedNanos), identity, supplied)
            }
        }.nanos
    }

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
        val blend = MirZoomBlend()
        fun move(value: MapViewport, notify: Boolean = true) {
            if (!active()) return
            val next = camera(value)
            val visible = mutableState.value.mir
            if (visible?.camera?.session == session) {
                blend.project(next)?.let { frame ->
                    mutableState.value = RasterRendererState(mir = visible.copy(camera = next, frame = frame))
                }
            }
            retainedViewport = next.viewport
            viewport.value = next.viewport
            mutableCamera.value = next
            if (notify) emit(MapEvent.ViewportChanged(next.viewport, next.visibleWindow))
        }
        var tiles: RasterTileSession? = null
        try {
            val layers = scene.layers.drawableLayers()
            val sourceSession = RasterTileSession.open(config.pyramid, layers, ::emit)
            tiles = sourceSession
            move(retainedViewport)
            coroutineScope {
                val commands = launch {
                    val zoom = MirButtonZoom(::nextFrameNanos)
                    var animation: Job? = null
                    controller.commands.collect { command ->
                        if (!controller.isCurrent(command) || !active()) return@collect
                        animation?.cancelAndJoin()
                        if (!controller.isCurrent(command) || !active()) return@collect
                        val current = camera(viewport.value)
                        if (command is CameraCommand.Zoom) {
                            animation = launch zoomAnimation@{
                                if (!controller.isCurrent(command)) return@zoomAnimation
                                val completed = zoom.animate(current, command.factor) {
                                    if (controller.isCurrent(command)) move(it)
                                }
                                controller.finish(command, if (completed) CameraMoveOutcome.COMPLETED else CameraMoveOutcome.REJECTED)
                            }
                            return@collect
                        }
                        zoom.cancel()
                        val target = when (command) {
                            is CameraCommand.Seek -> seekDestination(current, command.session, command.viewport)
                            is CameraCommand.Move -> if (command.session == session) cameraDestination(current, command.viewport) else null
                            else -> null
                        }
                        if (target == null) {
                            controller.finish(command, CameraMoveOutcome.REJECTED)
                        } else {
                            val seek = command is CameraCommand.Seek
                            move(target, notify = !seek)
                            controller.finish(command, CameraMoveOutcome.COMPLETED, if (seek) null else camera(target))
                        }
                    }
                }
                val transition = MirTileTransition()
                var fading: Job? = null
                fun present(snapshot: MapCameraSnapshot) {
                    if (!active()) return
                    val frame = blend.project(snapshot) ?: return
                    mutableState.value = RasterRendererState(mir = MirPresentation(
                        snapshot, frame, config.interactions, { move(it) },
                        { emit(MapEvent.Tap(it)) },
                        { emit(MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)) },
                    ))
                }
                fun publish(update: MirTileFrame) {
                    if (!active()) return
                    val snapshot = camera(viewport.value)
                    val selected = transition.frame(update, snapshot)
                    blend.update(if (selected === update.frame) update else MirTileFrame(snapshot, selected, update.pending))
                    present(snapshot)
                    if (blend.animating && fading?.isActive != true) fading = launch {
                        var last = nextFrameNanos()
                        while (active() && blend.animating) {
                            val now = nextFrameNanos()
                            blend.advance(now - last)
                            last = now
                            present(camera(viewport.value))
                        }
                    }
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
        val layers = content.layers.drawableLayers()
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
            fun snapshot() = referenceCamera(
                rendererSession, content.generation, config, size, MapPoint(map.centroidX, map.centroidY),
                map.scale, fit, requestedMax,
            )
            var seeking = false
            fun publishCamera(notify: Boolean) {
                val actual = snapshot()
                if (actual.viewport.center.isValid && actual.viewport.scale.isFinite() && actual.viewport.scale > 0) {
                    retainedViewport = actual.viewport
                    mutableCamera.value = actual
                    if (notify) emit(MapEvent.ViewportChanged(actual.viewport, actual.visibleWindow))
                }
            }
            map.setStateChangeListener { if (!seeking) publishCamera(notify = true) }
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
                    var animation: Job? = null
                    suspend fun animate(command: CameraCommand) {
                        if (!controls.isCurrent(command)) return
                        try {
                            val current = snapshot()
                            val requested = when (command) {
                                is CameraCommand.Cancel, is CameraCommand.Seek -> return
                                is CameraCommand.Zoom -> current.viewport.copy(scale = current.viewport.scale * command.factor)
                                is CameraCommand.Move -> {
                                    if (command.session != rendererSession) {
                                        controls.finish(command, CameraMoveOutcome.REJECTED)
                                        return
                                    }
                                    command.viewport
                                }
                            }
                            val destination = cameraDestination(current, requested)
                            if (destination == null) {
                                controls.finish(command, CameraMoveOutcome.REJECTED)
                                return
                            }
                            map.scrollTo(destination.center.x, destination.center.y,
                                destScale = destination.scale * fit, animationSpec = tween(300))
                            // MapCompose starts the animation asynchronously. Wait for it to
                            // settle before reporting the camera used to render the overlays.
                            if (command is CameraCommand.Move) delay(340)
                            if (!controls.isCurrent(command)) return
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
                    controls.commands.collect { command ->
                        if (!controls.isCurrent(command)) return@collect
                        animation?.cancelAndJoin()
                        if (!controls.isCurrent(command)) return@collect
                        if (command !is CameraCommand.Seek) {
                            animation = launch { animate(command) }
                            return@collect
                        }

                        val destination = seekDestination(snapshot(), command.session, command.viewport)
                        if (destination == null) {
                            controls.finish(command, CameraMoveOutcome.REJECTED)
                            return@collect
                        }
                        try {
                            map.getLayoutSize()
                            if (!controls.isCurrent(command)) return@collect
                            map.stopAnimations()
                            if (!controls.isCurrent(command)) return@collect
                            // MapCompose notifies after each setter. Publish only the settled seek pose.
                            seeking = true
                            map.scale = destination.scale * fit
                            map.snapScrollTo(destination.center.x, destination.center.y)
                            publishCamera(notify = false)
                            controls.finish(command, CameraMoveOutcome.COMPLETED)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            controls.finish(command, CameraMoveOutcome.REJECTED)
                        } finally {
                            seeking = false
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
