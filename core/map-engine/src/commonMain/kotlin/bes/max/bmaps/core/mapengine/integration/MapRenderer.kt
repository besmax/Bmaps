/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.integration

import bes.max.bmaps.core.mapengine.camera.CameraCommand
import bes.max.bmaps.core.mapengine.camera.CameraMoveOutcome
import bes.max.bmaps.core.mapengine.camera.MapController
import bes.max.bmaps.core.mapengine.vector.MirPresentation

import bes.max.bmaps.core.mapengine.*

import bes.max.bmaps.core.mapengine.camera.contains
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.cameraDestination
import bes.max.bmaps.core.mapengine.camera.centerInside
import bes.max.bmaps.core.mapengine.camera.content
import bes.max.bmaps.core.mapengine.diagnostics.LabGraphicsPreview
import bes.max.bmaps.core.mapengine.diagnostics.CompositionPreview
import bes.max.bmaps.core.mapengine.diagnostics.GraphicsPreview
import bes.max.bmaps.core.mapengine.graphics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.metrics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.metrics.MapPresentationProfile
import bes.max.bmaps.core.mapengine.diagnostics.tilted
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.MirZoomBlend
import bes.max.bmaps.core.mapengine.render.canReveal
import bes.max.bmaps.core.mapengine.graphics.decodeMirPixels
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.render.reproject
import bes.max.bmaps.core.mapengine.render.supportsVectorPair
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.tiles.DeviceLoad
import bes.max.bmaps.core.mapengine.tiles.MirTileFrame
import bes.max.bmaps.core.mapengine.tiles.MirTileFrames
import bes.max.bmaps.core.mapengine.tiles.TileSession
import bes.max.bmaps.core.mapengine.tiles.TileTrial
import bes.max.bmaps.core.mapengine.tiles.TileTrialControls
import bes.max.bmaps.core.mapengine.vector.InspectedTile
import bes.max.bmaps.core.mapengine.graphics.FrameSubmission
import bes.max.bmaps.core.mapengine.vector.VectorInspectionState
import bes.max.bmaps.core.mapengine.vector.MapVectorName
import bes.max.bmaps.core.mapengine.vector.VectorOptions
import bes.max.bmaps.core.mapengine.tiles.TileRequest
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.exp
import kotlin.math.ln
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal fun List<TileLayer>.drawableLayers() = filter { it.visible && it.opacity > 0f }

internal data class MapRendererState(val mir: MirPresentation? = null)
data class MapRendererEvent(val generation: Int, val event: MapEvent)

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

internal class MirTileTransition(
    private val clock: TimeSource = TimeSource.Monotonic,
    private val singleLayer: Boolean = true,
) {
    private var displayed: MirTileFrame? = null
    val options get() = displayed?.options ?: VectorOptions()
    val names get() = displayed?.names.orEmpty()
    val evicted get() = displayed?.evicted ?: 0
    val inspected get() = displayed?.inspected.orEmpty()
    private var zoomCenter: MapPoint? = null
    private var panStarted: TimeMark? = null

    fun grid(update: MirTileFrame, snapshot: MapCameraSnapshot): MirTileFrame {
        val previous = displayed
        if (singleLayer && update.pending && previous != null && !previous.pending && previous.canReveal(update)) {
            // Keep the settled labels until the new grid owns the whole viewport.
            return update.copy(names = emptyList(), inspected = emptyList())
        }
        val selected = frame(update, snapshot)
        // The blend retains only texture grids. Inspection data belongs to the displayed frame.
        return if (selected === update.frame) update.copy(names = emptyList(), inspected = emptyList())
        else MirTileFrame(update.camera.copy(viewport = snapshot.viewport, visibleWindow = snapshot.visibleWindow),
            selected, update.pending, options = update.options)
    }

    fun frame(update: MirTileFrame, snapshot: MapCameraSnapshot): MirGraphicsFrame {
        val current = update.at(snapshot)
        val previous = displayed
        if (update.pending && previous != null && previous.frame.draws.isNotEmpty()) {
            val zooming = previous.camera.viewport.scale != update.camera.viewport.scale
            if (zooming || previous.options != update.options || current.draws.isEmpty()) {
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
            // A vector triangle repeats its final vertex. Its base tile already owns the footprint.
            if (xy[4] == xy[6] && xy[5] == xy[7]) continue
            val left = maxOf(0f, xy[0])
            val right = minOf(width.toFloat(), xy[2])
            val top = maxOf(0f, xy[1])
            val bottom = minOf(height.toFloat(), xy[5])
            if (right > left && bottom > top) footprints.add(Rect(left, top, right, bottom))
        }
        return footprints.sumOf { it.width.toDouble() * it.height }
    }
}

class MapRenderer internal constructor(private val tileBudget: bes.max.mir.tiles.TileWorkBudget?) {
    constructor() : this(null)

    val usesMir: Boolean get() = true
    internal val viewerPitch = MutableStateFlow(0)
    internal val frames = FrameSubmission()
    internal val inspection = VectorInspectionState(frames)
    internal val preview = MutableStateFlow<LabGraphicsPreview?>(null)
    val supportsPairedMaps get() = supportsVectorPair
    val acceptedGraphics = frames.projection
    val comparingMaps = inspection.paired.asStateFlow()

    fun compareMaps(enabled: Boolean) {
        if (enabled && !supportsPairedMaps) return
        if (enabled) viewerPitch.value = 0
        inspection.paired.value = enabled
        if (enabled) trials.requested.value = TileTrial.Standard
        setVectorInspection(enabled)
        inspection.path.value = if (enabled) MapVectorPath.Indexed else MapVectorPath.Cpu
    }

    private val trials = TileTrialControls()
    internal fun bindLoadProbe(probe: () -> DeviceLoad): () -> Unit {
        trials.probe = probe
        return { if (trials.probe === probe) trials.probe = { DeviceLoad() } }
    }

    val tileTrial = trials.requested.asStateFlow()
    val tileConstraint = trials.constraint.asStateFlow()
    val poolLimit = TileSession.poolLimit.asStateFlow()
    val appliedRequests = trials.requests.asStateFlow()
    val appliedPainters = trials.painters.asStateFlow()
    val appliedTrial = trials.applied.asStateFlow()
    val trialBusy = trials.busy.asStateFlow()

    fun setTileTrial(trial: TileTrial) {
        if (inspection.active.value && !inspection.paired.value) trials.requested.value = trial
    }

    val vectorPath = inspection.path.asStateFlow()
    val vectorVisibility = inspection.visibility.asStateFlow()
    val vectorStats = inspection.stats.asStateFlow()
    val vectorCategories = inspection.categories.asStateFlow()
    val hiddenVectorCategories = inspection.hidden.asStateFlow()
    val selectedVectorFeature = inspection.selection.asStateFlow()

    private var labCapture: MapPresentationCapture? = null

    fun setVectorInspection(enabled: Boolean) {
        if (!enabled && inspection.paired.value) return
        if (enabled && presentationCapture.value == null) labCapture = startPresentationProfiling()
        if (!enabled) {
            trials.requested.value = TileTrial.Adaptive
            setAdaptiveInertia(false)
            labCapture?.let { stopPresentationProfiling(it) }
            labCapture = null
        }
        inspection.inspection(enabled)
    }
    fun setCompositionPreview(enabled: Boolean) {
        preview.value = if (enabled) (preview.value as? CompositionPreview) ?: CompositionPreview() else null
    }

    fun setGraphicsPreview(mode: MapGraphicsMode, x: Float, y: Float, pitch: Int = 0, area: MapWindow? = null,
        field: FieldTerrain? = null, azimuth: Int = 315) {
        preview.value = if (mode == MapGraphicsMode.Off) null else GraphicsPreview(mode, x, y, if (mode.tilted) pitch else 0, area, field, azimuth)
    }

    fun setVectorPath(path: MapVectorPath) {
        if (!inspection.paired.value) inspection.path.value = path
    }
    fun clearVectorFeature() = inspection.dismiss()
    fun setVectorCategoryVisible(id: String, visible: Boolean) {
        inspection.hidden.update { if (visible) it - id else it + id }
    }

    private val night = MutableStateFlow(false)
    val vectorNight = night.asStateFlow()

    fun setVectorNight(enabled: Boolean) { night.value = enabled }

    private val economy = MutableStateFlow(false)
    val vectorEconomy = economy.asStateFlow()

    fun setVectorEconomy(enabled: Boolean) { economy.value = enabled }


    private data class Content(val generation: Int, val config: MapConfig, val layers: List<TileLayer>)
    private class FrameClockBinding(val clock: MonotonicFrameClock) {
        val identity = Any()
    }
    private data class FrameTime(val nanos: Long, val clockIdentity: Any?, val suppliedNanos: Long)

    private val content = MutableStateFlow<Content?>(null)
    internal val mirContentGeneration: Flow<Int?> = content.map { it?.generation }.distinctUntilChanged()
    private val size = MutableStateFlow(IntSize.Zero)
    private val mutableState = MutableStateFlow(MapRendererState())
    internal val state = mutableState.asStateFlow()
    private val mutableCamera = MutableStateFlow<MapCameraSnapshot?>(null)
    /** Bounded editing and restoration pose. Pointer projections use the transient presentation pose. */
    val camera = mutableCamera.asStateFlow()
    private val eventChannel = Channel<MapRendererEvent>(64, BufferOverflow.DROP_OLDEST)
    val events = eventChannel.receiveAsFlow()
    val controller = MapController()
    val adaptiveInertia = controller.adaptiveInertia.asStateFlow()

    fun setAdaptiveInertia(enabled: Boolean) {
        controller.adaptiveInertia.value = enabled && inspection.active.value
    }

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

    fun setContent(generation: Int, config: MapConfig, layers: List<TileLayer>) {
        require(layers.map { it.id }.distinct().size == layers.size)
        inspection.clear()
        content.value = Content(generation, config, layers)
        mutableCamera.value = null
        controller.cancelMove()
    }

    fun clearContent() { inspection.clear(); content.value = null; mutableCamera.value = null; controller.cancelMove() }
    internal fun resize(value: IntSize) {
        if (value.width > 0 && value.height > 0) size.value = value
    }

    suspend fun run() {
        runMir()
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
            if (active()) eventChannel.trySend(MapRendererEvent(scene.generation, event))
        }
        fun camera(value: MapViewport) = mirCamera(session, scene.generation, config, bounds, value).let {
            val pitch = viewerPitch.value
            if (pitch == 0) it else it.copy(pitch = pitch)
        }
        val layers = scene.layers.drawableLayers()
        val blend = MirZoomBlend(fadeTiles = layers.size == 1)
        fun move(value: MapViewport, notify: Boolean = true) {
            if (!active()) return
            val next = camera(value)
            val visible = mutableState.value.mir
            if (visible?.camera?.session == session) {
                blend.project(next)?.let { frame ->
                    mutableState.value = MapRendererState(mir = visible.copy(camera = next, frame = frame))
                }
            }
            // Only the presentation can move beyond coverage. Retention and editing require a valid center.
            retainedViewport = next.viewport.centerInside(config.pyramid.content)
            viewport.value = next.viewport
            val logical = if (retainedViewport === next.viewport) next else camera(retainedViewport)
            mutableCamera.value = logical
            if (notify) emit(MapEvent.ViewportChanged(logical.viewport, logical.visibleWindow))
        }
        var tiles: TileSession? = null
        try {
            val sourceSession = TileSession.open(config.pyramid, layers, ::emit, budget = tileBudget, capture = { presentationCapture.value })
            tiles = sourceSession
            move(retainedViewport.centerInside(config.pyramid.content))
            coroutineScope {
                val tilt = launch {
                    viewerPitch.collect { pitch ->
                        if (mutableCamera.value?.pitch != pitch) move(viewport.value, notify = false)
                    }
                }
                val commands = launch {
                    val zoom = MirButtonZoom(::nextFrameNanos)
                    var animation: Job? = null
                    controller.commands.collect { command ->
                        if (!controller.isCurrent(command) || !active()) return@collect
                        animation?.cancelAndJoin()
                        if (!controller.isCurrent(command) || !active()) return@collect
                        if (command is CameraCommand.Cancel && command.gesture) {
                            zoom.cancel()
                            controller.finish(command, CameraMoveOutcome.COMPLETED)
                            return@collect
                        }
                        if (viewport.value.center !in config.pyramid.content) move(retainedViewport, notify = false)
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
                            move(target.centerInside(config.pyramid.content), notify = !seek)
                            controller.finish(command, CameraMoveOutcome.COMPLETED, if (seek) null else camera(retainedViewport))
                        }
                    }
                }
                val transition = MirTileTransition(singleLayer = layers.size == 1)
                var fading: Job? = null
                fun present(snapshot: MapCameraSnapshot) {
                    if (!active()) return
                    val frame = blend.project(snapshot) ?: return
                    mutableState.value = MapRendererState(mir = MirPresentation(
                        snapshot, frame, config.interactions, { move(it) },
                        { emit(MapEvent.Tap(it)) },
                        { emit(MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)) },
                        transition.names, transition.inspected, transition.evicted, transition.options,
                    ))
                }
                fun publish(update: MirTileFrame) {
                    if (!active()) return
                    val snapshot = camera(viewport.value)
                    blend.update(transition.grid(update, snapshot), update.camera)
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
                        val frames = MirTileFrames(sourceSession, layers, ::decodeMirPixels, config.availableLevels,
                            trials = trials)
                        val plans = if (sourceSession.denseGrid) {
                            combine(viewport, economy, night, inspection.path, inspection.active) { value, saving, dark, path, inspect ->
                                TileRequest(camera(value), VectorOptions(
                                    economy = saving, night = dark, path = path, inspection = inspect,
                                ))
                            }
                        } else viewport.map { TileRequest(camera(it)) }
                        val angles = combine(viewerPitch, preview) { pitch, preview ->
                            val graphics = preview as? GraphicsPreview
                            (graphics?.pitch ?: pitch) to (graphics?.elevatedSurface == true)
                        }.distinctUntilChanged()
                        frames.loadRequests(plans.combine(angles) { request, (pitch, elevated) ->
                            val snapshot = request.camera
                            if (pitch == snapshot.pitch && !elevated) request
                            else request.copy(camera = snapshot.copy(pitch = pitch, elevatedSurface = elevated))
                        }).collect { publish(it) }
                    }
                } finally {
                    tilt.cancel()
                    commands.cancel()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emit(MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION))
        } finally {
            closed = true
            mutableState.value = MapRendererState()
            controller.retire(session)
            if (mutableCamera.value?.session == session) mutableCamera.value = null
            tiles?.close()
        }
    }
}
