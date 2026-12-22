/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.camera.MapTiltGesture
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.diagnostics.control
import bes.max.bmaps.core.mapengine.diagnostics.tilted
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.terrain.previewFlightPose
import bes.max.bmaps.core.mapengine.vector.MapVectorTile
import bes.max.bmaps.feature.viewer.map.ui.viewerImmersiveGesture
import bes.max.mir.ClusterExpansion
import bes.max.mir.ScenePoint
import bes.max.mir.graphics.MapComparison
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.core.mapengine.*
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import bes.max.bmaps.feature.viewer.lab.MirLabCamera.Pane
import org.jetbrains.compose.resources.ExperimentalResourceApi
import kotlin.math.nextDown
import kotlin.math.nextUp
import kotlin.math.pow

internal fun labPaneSize(area: IntSize, split: Boolean, landscape: Boolean) = when {
    !split -> area
    landscape -> IntSize(area.width / 2, area.height)
    else -> IntSize(area.width, area.height / 2)
}

internal val Pane.canvasPreview: Boolean get() = this == Pane.Secondary

internal fun LabOptions.forPane(pane: Pane): LabOptions = when (pane) {
    Pane.Primary -> this
    Pane.Secondary -> copy(mode = if (mode == MapMarkerMode.Compose) MapMarkerMode.Hybrid else MapMarkerMode.Compose)
}

internal data class LabCameraLimits(
    val reference: ClosedFloatingPointRange<Double>,
    val panes: Map<Pane, ClosedFloatingPointRange<Double>>,
)

internal fun labCameraLimits(
    config: MapConfig,
    referenceSize: IntSize,
    paneSizes: Map<Pane, IntSize>,
): LabCameraLimits? {
    if (paneSizes.isEmpty() || referenceSize.width <= 0 || referenceSize.height <= 0 ||
        paneSizes.values.any { it.width <= 0 || it.height <= 0 }) return null
    val pyramid = config.pyramid
    val tile = pyramid.tileSize * 2.0.pow(pyramid.levels.max - pyramid.levels.min)
    val width = pyramid.columns * tile
    val height = pyramid.rows * tile
    fun fit(size: IntSize) = minOf(size.width.toDouble() / width, size.height.toDouble() / height)

    val referenceFit = fit(referenceSize)
    val paneFits = paneSizes.mapValues { fit(it.value) }
    val absoluteMin = paneFits.values.maxOf { config.minScale * it }
    val absoluteMax = paneFits.values.minOf { paneFit ->
        config.maxScale?.times(paneFit) ?: maxOf(2.0, config.minScale * paneFit)
    }
    if (absoluteMin > absoluteMax) return null

    fun relativeLimits(fit: Double): ClosedFloatingPointRange<Double> {
        val low = if (config.minScale * fit == absoluteMin) config.minScale else absoluteMin / fit
        val high = config.maxScale?.takeIf { it * fit == absoluteMax } ?: absoluteMax / fit
        // Round inward when the common scale is converted back to the pane's fit.
        val safeHigh = if (high * fit > absoluteMax) high.nextDown() else high
        return (if (low * fit < absoluteMin) low.nextUp() else low)..safeHigh
    }

    val panes = paneFits.mapValues { relativeLimits(it.value) }
    if (panes.values.any { it.isEmpty() }) return null
    val reference = relativeLimits(referenceFit)
    val minScale = maxOf(reference.start, panes.maxOf { (pane, limits) -> limits.start * (paneFits.getValue(pane) / referenceFit) })
    val maxScale = minOf(reference.endInclusive,
        panes.minOf { (pane, limits) -> limits.endInclusive * (paneFits.getValue(pane) / referenceFit) })
    return if (minScale <= maxScale) LabCameraLimits(minScale..maxScale, panes) else null
}

internal fun MapConfig.withLabScaleLimits(range: ClosedFloatingPointRange<Double>): MapConfig = copy(
    initialViewport = initialViewport.copy(scale = initialViewport.scale.coerceIn(range)),
    minScale = range.start,
    maxScale = range.endInclusive,
)

private const val BUTTON_MOTION_NANOS = 240_000_000L
private const val NANOS_PER_MILLI = 1_000_000L

internal class LabButtonMotion(private val camera: MirLabCamera, private val targetCamera: MirLabCamera) {
    class Request(val start: MapViewport, val target: MapViewport)

    var request by mutableStateOf<Request?>(null)
        private set

    fun focus(target: MapViewport) = retarget { it.setPose(target) }

    fun zoom(factor: Double): Request? = retarget { it.zoom(factor) }

    fun scroll(pane: Pane, delta: Offset): Request? = retarget { it.scroll(pane, delta) }

    fun cancel() { request = null }

    fun advance(motion: Request, elapsedNanos: Long): Boolean {
        if (request !== motion) return false
        val progress = elapsedNanos.coerceIn(0L, BUTTON_MOTION_NANOS).toDouble() / BUTTON_MOTION_NANOS
        val eased = progress * progress * (3 - 2 * progress)
        camera.replay(motion.start, motion.target, eased)
        if (progress < 1.0) return true
        request = null
        return false
    }

    private fun retarget(change: (MirLabCamera) -> Unit): Request? {
        val displayed = camera.viewport
        val pending = request
        // Resolve bounds with the same pane geometry without publishing the destination to either renderer.
        targetCamera.setPose(pending?.target ?: displayed)
        change(targetCamera)
        val target = targetCamera.viewport
        if (target == pending?.target) return pending
        return (if (target == displayed) null else Request(displayed, target)).also { request = it }
    }
}

internal fun LabClocks.advanceSplit(deltaMillis: Long, replaying: Boolean, animateObjects: Boolean, objectsPaused: Boolean): LabClocks =
    copy(camera = camera.copy(paused = !replaying)).advance(deltaMillis, animateObjects && !objectsPaused)

private suspend fun labFrameDeltas(tick: (Long) -> Unit) {
    var last = withFrameNanos { it }
    var remainder = 0L
    while (currentCoroutineContext().isActive) {
        val now = withFrameNanos { it }
        val elapsed = (now - last).coerceAtLeast(0L) + remainder
        last = now
        remainder = elapsed % NANOS_PER_MILLI
        if (elapsed >= NANOS_PER_MILLI) tick(elapsed / NANOS_PER_MILLI)
    }
}

@Composable
internal fun LabWorkspace(session: LabSession, state: LabWorkspaceState) {
    val config = session.map.config
    var host by state.host
    var split by state.split
    var animationTime by state.animationTime
    var playing by state.playing
    var objectsPaused by state.objectsPaused
    var failedPanes by remember(session, host.revision) { mutableStateOf(emptySet<Pane>()) }
    var credits by remember { mutableStateOf(false) }
    var options by state.options
    val mapOnly = options.preset == MirLabPreset.RASTER_ONLY
    LaunchedEffect(session,mapOnly) {
        if (mapOnly) {
            session.prepareSurface()
            val mode = session.availableMode(options.graphics)
            if (mode != options.graphics) {
                playing = false
                options = options.copy(graphics = mode)
            }
        }
    }
    val vectors = if (options.showVectors(session.bundled)) key(session) {
        produceState<List<MapVectorTile>?>(null) { value = labVectorTiles() }.value
    } else null
    val trackSize = if (options.preset == MirLabPreset.TRACK) options.trackSize else LabTrackSize.ORIGINAL
    val track = rememberLabTrack(trackSize)
    val stroke = if (options.preset == MirLabPreset.TRACK && track.sourceCount == trackSize.vertices)
        rememberLabStroke(track, options.useGradient()) else null
    val scene = remember(options.preset, options.density, options.stressMarkers, track) { options.liveScene(track) }
    val durationScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val animateObjects = options.animated && durationScale > 0f && scene.preset != MirLabPreset.RASTER_ONLY
    var draft by state.draft
    var members by remember(scene, options.cluster) { mutableStateOf<LabGroup?>(null) }
    val editing = scene.preset == MirLabPreset.EDITING
    val artwork by produceState<MirLabNativeArt?>(null) { value = MirLabNativeArt.load() }
    val replay = remember { MirLabScene(41, MirLabPreset.RASTER_ONLY, MirLabDensity.N100) }
    LaunchedEffect(animateObjects, objectsPaused, scene.preset) {
        if (animateObjects && !objectsPaused && scene.preset != MirLabPreset.CLUSTERS && scene.preset != MirLabPreset.DENSE_POINTS) {
            labFrameDeltas { delta ->
                animationTime = LabClocks(host.playback, animationTime)
                    .advanceSplit(delta, replaying = false, animateObjects = true, objectsPaused = objectsPaused)
                    .animationMillis
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        Column {
            if (!options.immersive) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button({
                    if (split) failedPanes = failedPanes - Pane.Secondary
                    split = !split
                }) {
                    Text(stringResource(if (split) Res.string.lab_single else Res.string.lab_split))
                }
                if (failedPanes.isNotEmpty()) TextButton({ host = host.retry() }) {
                    Text(stringResource(Res.string.lab_retry))
                }
                TextButton({ playing = !playing }) {
                    val replayLabel = stringResource(Res.string.lab_play)
                    Text(if (playing) "$replayLabel · ${stringResource(Res.string.lab_stop)}" else replayLabel)
                }
                TextButton({ objectsPaused = !objectsPaused }, enabled = animateObjects) {
                    val motionLabel = stringResource(Res.string.lab_motion)
                    val action = stringResource(if (objectsPaused) Res.string.lab_resume else Res.string.lab_stop)
                    Text("$motionLabel · $action")
                }
                TextButton({ credits = true }) { Text(stringResource(Res.string.lab_credits)) }
            }
            if (!options.immersive) LabControls(options, session.bundled, session.modes) {
                if (options.preset != it.preset || options.density != it.density || options.cluster != it.cluster ||
                    options.stressMarkers != it.stressMarkers || options.trackSize != it.trackSize) {
                    host = host.copy(playback = host.playback.copy(selectedId = null, expandedId = null))
                }
                if (options.graphics != it.graphics) playing = false
                options = it
            }
            if (options.preset == MirLabPreset.TRACK && stroke == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (options.showVectors(session.bundled) && vectors?.isEmpty() == true) {
                Text(stringResource(Res.string.lab_error))
            }
            if (editing) LabEditBar(draft, host.viewport.center) { draft = it }
            val immersive = if (options.tiltEnabled) viewerImmersiveGesture(options.immersive, {
                options = options.copy(immersive = !options.immersive)
            }, tiltEnabled = true) else Modifier
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().then(immersive)) {
                val area = IntSize(constraints.maxWidth, constraints.maxHeight)
                val size = labPaneSize(area, split, landscape)
                if (size.width < 1 || size.height < 1) return@BoxWithConstraints
                val panes = if (split) Pane.entries.toList() else listOf(Pane.Primary)
                val limits = remember(config, size, panes) { labCameraLimits(config, size, panes.associateWith { size }) }
                if (limits == null) {
                    Text(stringResource(Res.string.lab_error), Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.error)
                    return@BoxWithConstraints
                }
                fun fittedCamera() =
                    MirLabCamera(config.pyramid, size, host.viewport, limits.reference.start, limits.reference.endInclusive).apply {
                        panes.forEach {
                            val range = limits.panes.getValue(it)
                            setPane(it, size, range.start, range.endInclusive)
                        }
                    }
                val camera = remember(size, limits) { fittedCamera() }
                val buttonMotion = remember(camera) { LabButtonMotion(camera, fittedCamera()) }
                fun publish() { host = host.copy(viewport = camera.viewport) }
                LaunchedEffect(camera) { publish() }
                val request = buttonMotion.request
                LaunchedEffect(buttonMotion, request, playing) {
                    if (playing) {
                        buttonMotion.cancel()
                    } else if (request != null) {
                        val start = withFrameNanos { it }
                        while (isActive) {
                            val elapsed = withFrameNanos { it } - start
                            if (playing || buttonMotion.request !== request) break
                            val ongoing = buttonMotion.advance(request, elapsed)
                            publish()
                            if (!ongoing) break
                        }
                    }
                }
                val region = remember(camera, options.graphics, session.terrain) {
                    session.terrain?.bounds ?: camera.terrainWindow()
                }
                val startScale = remember(camera, options.graphics) { camera.viewport.scale }
                LaunchedEffect(camera, playing, options.graphics, session.terrain) {
                    if (playing && options.graphics == MapGraphicsMode.Flight) {
                        if (session.availableMode(options.graphics) != MapGraphicsMode.Flight) return@LaunchedEffect
                        val flight = LabFlight(region, startScale, session.terrain)
                        try {
                            labFrameDeltas { delta ->
                                if (playing) {
                                    val pose = flight.advance(delta)
                                    if (pose == null) playing = false else {
                                        camera.setPose(pose)
                                        publish()
                                    }
                                }
                            }
                        } finally {
                            flight.stop()
                        }
                    } else if (playing) labFrameDeltas { delta ->
                        if (playing) {
                            val playback = LabClocks(host.playback, animationTime)
                                .advanceSplit(delta, replaying = true, animateObjects = false, objectsPaused = false).camera
                            camera.replay(replay.cameraAt(playback.elapsedMillis))
                            host = host.copy(viewport = camera.viewport, playback = playback)
                        }
                    }
                }
                val handle = remember(options.graphics) { mutableStateOf(Offset(.5f, .5f)) }
                Layout(content = {
                    panes.forEach { pane ->
                        key(pane, host.revision) {
                            val range = limits.panes.getValue(pane)
                            val paneHost = host.copy(viewport = camera.viewportFor(pane) ?: host.viewport,
                                playback = host.playback.copy(elapsedMillis = animationTime, paused = objectsPaused || !animateObjects))
                            LabPane(session, pane, handle, region, range, paneHost, scene, stroke, options.forPane(pane), vectors.orEmpty(), artwork,
                                if (editing) draft else null, failed = pane in failedPanes,
                                onPitch = { options = options.copy(pitch = it) },
                                tap = {
                                    if (editing) draft = draft.tap(it)
                                    else host = host.copy(playback = host.playback.dismissSelection())
                                }, select = { id ->
                                    if (editing) draft = draft.select(id)
                                    else host = host.copy(playback = host.playback.select(id))
                                }, expand = { group ->
                                    playing = false
                                    host = host.copy(playback = host.playback.dismissSelection())
                                    members = group
                                }, zoomGroup = { center, factor ->
                                    playing = false
                                    host = host.copy(playback = host.playback.dismissSelection())
                                    buttonMotion.focus(MapViewport(center, camera.viewport.scale * factor))
                                }, onTouch = { playing = false; buttonMotion.cancel() }, onExpand = {
                                    playing = false
                                    buttonMotion.cancel()
                                    host = host.copy(playback = host.playback.dismissSelection())
                                }, onMove = { center, pan, zoom ->
                                playing = false
                                buttonMotion.cancel()
                                camera.gesture(pane, center, center + pan, zoom)
                                publish()
                            }, onError = { revision ->
                                if (revision == host.revision && (split || pane == Pane.Primary)) {
                                    failedPanes = failedPanes + pane
                                }
                            })
                        }
                    }
                }, modifier = Modifier.fillMaxSize()) { children, _ ->
                    val measured = children.map { it.measure(Constraints.fixed(size.width, size.height)) }
                    layout(area.width, area.height) {
                        measured.forEachIndexed { index, placeable ->
                            placeable.place(index * (area.width - size.width), index * (area.height - size.height))
                        }
                    }
                }
                if (!options.immersive) Row(Modifier.align(Alignment.BottomCenter).background(MaterialTheme.colorScheme.surface.copy(alpha = .94f),
                    MaterialTheme.shapes.large).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically) {
                    LabControl("−") { playing = false; buttonMotion.zoom(.5) }
                    LabControl("+") { playing = false; buttonMotion.zoom(2.0) }
                    fun scroll(dx: Float, dy: Float) {
                        playing = false
                        buttonMotion.scroll(panes.first(), Offset(dx, dy) * (minOf(size.width, size.height) * .06f))
                    }
                    LabControl("←") { scroll(-1f, 0f) }
                    LabControl("↑") { scroll(0f, -1f) }
                    LabControl("↓") { scroll(0f, 1f) }
                    LabControl("→") { scroll(1f, 0f) }
                    TextButton({ playing = false; buttonMotion.cancel(); camera.setPose(config.initialViewport); publish() }) {
                        Text(stringResource(Res.string.lab_reset))
                    }
                    MirLabBenchmark(state, failed = failedPanes.isNotEmpty()) { elapsed ->
                        buttonMotion.cancel()
                        if (elapsed == null) camera.setPose(host.viewport)
                        else camera.replay(replay.cameraAt(elapsed))
                        publish()
                    }
                }
            }
        }
    }
    members?.let { group ->
        AlertDialog(
            onDismissRequest = { members = null },
            title = { Text(stringResource(Res.string.lab_cluster_size, group.ids.size.toString())) },
            text = {
                ClusterMemberList(group.ids) { id ->
                    members = null
                    host = host.copy(playback = host.playback.select(id))
                }
            },
            confirmButton = { TextButton({ members = null }) { Text(stringResource(Res.string.lab_done)) } },
        )
    }
    if (credits) LabCredits { credits = false }
}

@Composable
private fun LabPane(session: LabSession, pane: Pane, handle: MutableState<Offset>, area: MapWindow, scaleLimits: ClosedFloatingPointRange<Double>, host: MirLabHost,
    scene: MirLabScene, stroke: bes.max.mir.graphics.ScreenStroke?, options: LabOptions, vectors: List<MapVectorTile>, art: MirLabNativeArt?, draft: MirLabEdit?, failed: Boolean,
    onPitch: (Int) -> Unit, tap: (MapPoint) -> Unit, select: (Int) -> Unit,
    expand: (LabGroup) -> Unit, zoomGroup: (MapPoint, Double) -> Unit, onTouch: () -> Unit, onExpand: () -> Unit, onMove: (Offset, Offset, Float) -> Unit, onError: (Int) -> Unit) {
    val paneSession = remember(session, scaleLimits) { LabPaneSession(session, scaleLimits) }
    val renderer = paneSession.renderer
    val mode = session.availableMode(options.graphics)
    val center = handle.value
    val accepted by renderer.acceptedGraphics.collectAsStateWithLifecycle()
    LaunchedEffect(renderer, options.composition, mode, center, options.pitch, area, options.azimuth, session.terrain) {
        if (mode == MapGraphicsMode.Off) renderer.setCompositionPreview(options.composition)
        else renderer.setGraphicsPreview(mode, center.x, center.y, options.pitch, area, session.terrain, options.azimuth)
    }
    val snapshot by renderer.camera.collectAsStateWithLifecycle()
    val unit = LocalDensity.current.density
    var spider by remember(scene, options.cluster, options.stressMarkers, options.expansion, host.viewport, snapshot?.layout) {
        mutableStateOf<LabSpider?>(null)
    }
    val touch by rememberUpdatedState({ spider = null; onTouch() })
    val move by rememberUpdatedState(onMove)
    var tiles by remember(renderer) { mutableIntStateOf(0) }
    val viewport = host.viewport.copy(scale = host.viewport.scale.coerceIn(scaleLimits))
    LabRunner(paneSession, viewport, host.revision, tap, { tiles = it }, onError)
    LaunchedEffect(renderer, snapshot?.session, viewport) {
        snapshot?.let { renderer.controller.seek(it.session, viewport) }
    }
    val changePitch by rememberUpdatedState(onPitch)
    val pitch by rememberUpdatedState(options.pitch)
    val gestures = Modifier.pointerInput(renderer, pane, mode, options.tiltEnabled) {
        awaitEachGesture {
            val down = awaitFirstDown(false, PointerEventPass.Initial)
            val active = accepted?.takeIf { it.mode == mode && it.width == size.width && it.height == size.height }
            if (!pane.canvasPreview && active != null &&
                mode.captures(size, Offset(active.x, active.y), down.position, 18.dp.toPx())) {
                val origin = Offset(active.x, active.y)
                down.consume()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val finger = event.changes.firstOrNull { it.id == down.id }
                    event.changes.forEach { it.consume() }
                    if (finger == null) break
                    val delta = finger.position - down.position
                    handle.value = Offset(
                        (origin.x + delta.x / size.width).coerceIn(0f, 1f),
                        (origin.y + delta.y / size.height).coerceIn(0f, 1f),
                    )
                } while (finger.pressed)
                return@awaitEachGesture
            }
            touch()
            val tilt = if (options.tiltEnabled && mode.tilted)
                MapTiltGesture(viewConfiguration.touchSlop, size.height, pitch) else null
            var moving = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (tilt != null && tilt.intercept(event, changePitch)) {
                    if (event.changes.none { it.pressed }) break
                    continue
                }
                val primary = event.changes.firstOrNull { it.pressed } ?: break
                val multi = event.changes.count { it.pressed } > 1
                if (!moving && !multi && (primary.position - down.position).getDistance() <= viewConfiguration.touchSlop) continue
                val previous = if (!moving && !multi) down.position else event.calculateCentroid(false)
                val current = event.calculateCentroid(true)
                if (previous != Offset.Unspecified && current != Offset.Unspecified) {
                    val submitted = accepted?.takeIf {
                        !pane.canvasPreview && it.mode == mode && it.width == size.width && it.height == size.height
                    }
                    val view = submitted?.view
                    if (view == null) {
                        move(previous, current - previous, event.calculateZoom())
                    } else {
                        fun Offset.pixel() = ScenePoint(x.toDouble(), y.toDouble())
                        fun ScenePoint.offset() = Offset(x.toFloat(), y.toFloat())
                        val anchors = submitted.surface?.anchors(previous.pixel(), current.pixel())
                        val from = anchors?.first ?: view.ground(previous.pixel())
                        val to = anchors?.second ?: view.ground(current.pixel())
                        if (from != null && to != null) move(from.offset(), to.offset()-from.offset(), event.calculateZoom())
                    }
                    moving = true
                }
                event.changes.forEach { it.consume() }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        LabLayer(renderer, scene, stroke, art, options, host.playback, draft, tiles, select, { group ->
            val camera = snapshot
            if (camera != null) {
                spider = null
                onExpand()
                val window = camera.visibleWindow
                val size = camera.layout
                when (val choice = group.expansion(options.expansion, window, size, unit,
                    viewport.scale, scaleLimits.endInclusive)) {
                    is ClusterExpansion.Zoom -> zoomGroup(group.center, choice.scale / viewport.scale)
                    is ClusterExpansion.Spider -> spider = LabSpider(group, group.center.screen(window, size), choice.positions)
                    ClusterExpansion.ListMembers -> expand(group)
                }
            }
        }, gestures, pane.canvasPreview, vectors)
        if (!pane.canvasPreview && (mode == MapGraphicsMode.Divider || mode == MapGraphicsMode.Lens)) {
            Canvas(Modifier.fillMaxSize()) {
                val active = accepted?.takeIf {
                    it.mode == mode && it.width == size.width.toInt() && it.height == size.height.toInt()
                } ?: return@Canvas
                val control = mode.control(active.width, active.height, active.x, active.y)
                fun outline(color: Color, width: Float) {
                    when (control) {
                        is MapComparison.Divider -> {
                            val x = control.x.toFloat()
                            drawLine(color, Offset(x, 0f), Offset(x, size.height), width)
                        }
                        is MapComparison.Lens -> drawCircle(color, control.radius.toFloat(),
                            Offset(active.x * size.width, active.y * size.height), style = Stroke(width))
                        null -> Unit
                    }
                }
                outline(Color.Black, 3.dp.toPx())
                outline(Color.White, 1.5.dp.toPx())
            }
        }
        spider?.let { active ->
            SpiderOverlay(active) { id -> spider = null; select(id) }
        }
        if (session.map.vector && !options.immersive) {
            LabPoiPanel(renderer, Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        if (failed) Surface(Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.errorContainer) {
            Text(stringResource(Res.string.lab_error), Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun LabControl(label: String, onClick: () -> Unit) {
    val click by rememberUpdatedState(onClick)
    var holding by remember { mutableStateOf(false) }
    LaunchedEffect(holding) {
        if (holding) {
            delay(350)
            while (isActive) { click(); delay(90) }
        }
    }
    Box(Modifier.size(42.dp).pointerInput(Unit) {
        detectTapGestures(onPress = {
            click()
            holding = true
            try { tryAwaitRelease() } finally { holding = false }
        })
    }, contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.titleLarge)
    }
}

@OptIn(ExperimentalResourceApi::class)
@Composable
private fun LabCredits(close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val unavailable = stringResource(Res.string.lab_failed)
    LaunchedEffect(Unit) {
        text = try {
            Res.readBytes("files/lab/credits.txt").decodeToString()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            unavailable
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(Res.string.lab_credits)) },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(close) { Text(stringResource(Res.string.lab_done)) } })
}

@Composable
private fun ClusterMemberList(ids: List<Int>, select: (Int) -> Unit) {
    LazyColumn(Modifier.heightIn(max = 360.dp)) {
        items(ids, key = { it }) { id -> ClusterMember(id) { select(id) } }
    }
}

@Composable
private fun ClusterMember(id: Int, select: () -> Unit) {
    TextButton(select, Modifier.fillMaxWidth()) { Text(stringResource(Res.string.lab_selection_id, id.toString())) }
}

internal fun MapGraphicsMode.captures(size: IntSize, center: Offset, pixel: Offset, tolerance: Float): Boolean {
    if (size.width <= 0 || size.height <= 0) return false
    if (this == MapGraphicsMode.Relief) {
        return kotlin.math.abs(pixel.x - size.width / 2f) <= 120f &&
            kotlin.math.abs(pixel.y - size.height / 2f) <= 120f
    }
    return control(size.width, size.height, center.x, center.y)
        ?.hitHandle(ScenePoint(pixel.x.toDouble(), pixel.y.toDouble()), tolerance.toDouble()) == true
}

internal class LabFlight(private val area: MapWindow, private val initialScale: Double, private val field: FieldTerrain? = null) {
    private var elapsed = 0L
    private var running = true

    fun advance(deltaMillis: Long): MapViewport? {
        if (!running) return null
        elapsed += deltaMillis.coerceIn(0L, 16000L-elapsed)
        if (elapsed == 16000L) stop()
        return previewFlightPose(area, initialScale, elapsed/16000.0, field)
    }

    fun stop() { running = false }
}
