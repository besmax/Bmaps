/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.core.mapengine.*
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metrox.viewmodel.metroViewModel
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
import kotlin.math.pow

internal fun labPaneSize(area: IntSize, split: Boolean, landscape: Boolean) = when {
    !split -> area
    landscape -> IntSize(area.width / 2, area.height)
    else -> IntSize(area.width, area.height / 2)
}

@Composable
internal fun LabWorkspace(session: LabSession) {
    val config = session.map.config
    var host by remember { mutableStateOf(MirLabHost(viewport = config.initialViewport)) }
    var split by remember { mutableStateOf(false) }
    var animationTime by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(LabOptions()) }
    val scene = remember(options.preset, options.density) { MirLabScene(41, options.preset, options.density) }
    var draft by remember(scene) { mutableStateOf(MirLabEdit.from(scene)) }
    val editing = scene.preset == MirLabPreset.EDITING
    val artwork by produceState<MirLabNativeArt?>(null) { value = MirLabNativeArt.load() }
    val replay = remember { MirLabScene(41, MirLabPreset.RASTER_ONLY, MirLabDensity.N100) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        Column {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!split) FilledTonalButton({ error = false; host = host.switch() }) {
                    Text(if (host.mir) "Mir ⇄ MapComposeMP" else "MapComposeMP ⇄ Mir")
                }
                Button({ split = !split; error = false }) {
                    Text(stringResource(if (split) Res.string.lab_single else Res.string.lab_split))
                }
                TextButton({ playing = !playing }) {
                    Text(stringResource(if (playing) Res.string.lab_stop else Res.string.lab_play))
                }
                TextButton({ credits = true }) { Text(stringResource(Res.string.lab_credits)) }
            }
            LabControls(options) {
                if (options.preset != it.preset || options.density != it.density) {
                    host = host.copy(playback = host.playback.copy(selectedId = null, expandedId = null))
                }
                options = it
            }
            if (editing) LabEditBar(draft, host.viewport.center) { draft = it }
            if (error) Text(stringResource(Res.string.lab_error), color = MaterialTheme.colorScheme.error)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val area = IntSize(constraints.maxWidth, constraints.maxHeight)
                val size = labPaneSize(area, split, landscape)
                if (size.width < 1 || size.height < 1) return@BoxWithConstraints
                val panes = if (split) Pane.entries.toList() else listOf(if (host.mir) Pane.Mir else Pane.MapCompose)
                val camera = remember(size, panes) {
                    MirLabCamera(config.pyramid, size, host.viewport, config.minScale, config.maxScale ?: 64.0).apply {
                        panes.forEach { setPane(it, size, config.minScale, config.maxScale) }
                    }
                }
                fun publish() { host = host.copy(viewport = camera.viewport) }
                LaunchedEffect(camera, playing, options) {
                    if (playing || (options.animated && scene.preset !in listOf(MirLabPreset.DENSE_POINTS, MirLabPreset.RASTER_ONLY))) {
                        var last = withFrameNanos { it }
                        while (isActive) {
                            val now = withFrameNanos { it }
                            val tick = LabClocks(host.playback.copy(paused = !playing), animationTime)
                                .advance((now - last) / 1_000_000L, options.animated)
                            last = now
                            animationTime = tick.animationMillis
                            if (playing) camera.replay(replay.cameraAt(tick.camera.elapsedMillis))
                            host = host.copy(viewport = camera.viewport, playback = tick.camera)
                        }
                    }
                }
                Layout(content = {
                    panes.forEach { pane ->
                        key(pane) {
                            LabPane(session, pane, host.copy(playback = host.playback.copy(elapsedMillis = animationTime)), scene, options, artwork, if (editing) draft else null,
                                tap = { if (editing) draft = draft.tap(it) }, select = { id ->
                                if (editing) draft = draft.select(id)
                                else
                                host = host.copy(playback = host.playback.select(id))
                            }, onMove = { center, pan, zoom ->
                                playing = false
                                camera.gesture(pane, center, center + pan, zoom)
                                publish()
                            }, onError = {
                                error = true
                                if (!split) host = host.failed(it)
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
                Row(Modifier.align(Alignment.BottomCenter).background(MaterialTheme.colorScheme.surface.copy(alpha = .94f),
                    MaterialTheme.shapes.large).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically) {
                    LabControl("−") { playing = false; camera.zoom(.5); publish() }
                    LabControl("+") { playing = false; camera.zoom(2.0); publish() }
                    fun scroll(dx: Float, dy: Float) {
                        playing = false
                        camera.scroll(panes.first(), Offset(dx, dy) * (minOf(size.width, size.height) * .06f))
                        publish()
                    }
                    LabControl("←") { scroll(-1f, 0f) }
                    LabControl("↑") { scroll(0f, -1f) }
                    LabControl("↓") { scroll(0f, 1f) }
                    LabControl("→") { scroll(1f, 0f) }
                    TextButton({ playing = false; camera.setPose(config.initialViewport); publish() }) {
                        Text(stringResource(Res.string.lab_reset))
                    }
                }
            }
        }
    }
    if (credits) LabCredits { credits = false }
}

@Composable
private fun LabPane(session: LabSession, pane: Pane, host: MirLabHost,
    scene: MirLabScene, options: LabOptions, art: MirLabNativeArt?, draft: MirLabEdit?, tap: (MapPoint) -> Unit, select: (Int) -> Unit,
    onMove: (Offset, Offset, Float) -> Unit, onError: (Int) -> Unit) {
    val renderer = remember { RasterMapRenderer(pane == Pane.Mir) }
    val snapshot by renderer.camera.collectAsStateWithLifecycle()
    val move by rememberUpdatedState(onMove)
    var tiles by remember { mutableIntStateOf(0) }
    LabRunner(session, renderer, host.viewport, host.revision, tap, { tiles = it }, onError)
    LaunchedEffect(snapshot?.session, host.viewport) {
        snapshot?.let { renderer.controller.seek(it.session, host.viewport) }
    }
    Box(Modifier.fillMaxSize().pointerInput(pane) {
        awaitEachGesture {
            val down = awaitFirstDown(false, PointerEventPass.Initial)
            var moving = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val primary = event.changes.firstOrNull { it.pressed } ?: break
                val multi = event.changes.count { it.pressed } > 1
                if (!moving && !multi && (primary.position - down.position).getDistance() <= viewConfiguration.touchSlop) continue
                val previous = if (!moving && !multi) down.position else event.calculateCentroid(false)
                val current = event.calculateCentroid(true)
                if (previous != Offset.Unspecified && current != Offset.Unspecified) {
                    move(previous, current - previous, event.calculateZoom())
                    moving = true
                }
                event.changes.forEach { it.consume() }
            }
        }
    }) {
        LabLayer(renderer, scene, art, options, host.playback, draft, tiles, select)
        Surface(Modifier.padding(8.dp), color = Color(0xDB11272C), shape = MaterialTheme.shapes.medium) {
            Text(if (renderer.usesMir) "Mir" else "MapComposeMP", Modifier.padding(10.dp, 5.dp),
                color = Color.White, style = MaterialTheme.typography.labelLarge)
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
    LaunchedEffect(Unit) { text = Res.readBytes("files/lab/credits.txt").decodeToString() }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(Res.string.lab_credits)) },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(close) { Text(stringResource(Res.string.lab_done)) } })
}
