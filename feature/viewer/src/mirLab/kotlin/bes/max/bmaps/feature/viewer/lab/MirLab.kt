/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.integration.MapRenderer

import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.core.mapengine.*
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.StringResource

const val mirLabEnabled = true

@Composable
fun MirLabEntry(open: () -> Unit) {
    OutlinedButton(open, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(Res.string.lab_entry))
            Text(stringResource(Res.string.lab_entry_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun MirLabScreen(back: () -> Unit) {
    val model = metroViewModel<MirLabViewModel>()
    val sources by model.sources.collectAsStateWithLifecycle()
    val bundled = LabSource(null, stringResource(Res.string.lab_world))
    val fields by model.fields.collectAsStateWithLifecycle()
    val source = model.comparison.source ?: bundled
    var menu by remember { mutableStateOf(false) }
    var showTour by rememberSaveable { mutableStateOf(false) }
    var current by remember(source) { mutableStateOf<LabSession?>(null) }
    var failed by remember(source) { mutableStateOf(false) }
    LaunchedEffect(source) {
        try {
            model.withMap(source) { map ->
                supervisorScope {
                    current = LabSession(map, this, bundled = source.id == null && !source.field)
                    awaitCancellation()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            current = null
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            val workspace = current?.let { model.comparison.workspace(it.map.config.initialViewport) }
            if (workspace?.options?.value?.immersive != true) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(back) { Text(stringResource(Res.string.lab_back)) }
                Box(Modifier.weight(1f)) {
                    TextButton({ menu = true }) { Text(source.name + " ▾", maxLines = 1) }
                    DropdownMenu(menu, { menu = false }) {
                        SourceList(listOf(bundled) + fields + sources) { model.comparison.select(it); menu = false }
                    }
                }
                TextButton({ showTour = true }) { Text(stringResource(Res.string.lab_help)) }
            }
            if (source.field) Text(stringResource(Res.string.lab_field_credit), style = MaterialTheme.typography.labelSmall)
            val session = current
            if (session != null && workspace != null) key(session) { LabWorkspace(session, workspace) }
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (failed) Text(stringResource(Res.string.lab_failed)) else CircularProgressIndicator()
            }
        }
    }
    if (showTour) LabTour { showTour = false }
}

@Composable
private fun LabTour(close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(Res.string.lab_tour_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LabTourSection(Res.string.lab_tour_start_title, Res.string.lab_tour_start)
                LabTourSection(Res.string.lab_tour_single_title, Res.string.lab_tour_single)
                LabTourSection(Res.string.lab_tour_split_title, Res.string.lab_tour_split)
                LabTourSection(Res.string.lab_tour_examples_title, Res.string.lab_tour_examples)
                LabTourSection(Res.string.lab_tour_limits_title, Res.string.lab_tour_limits)
                LabTourSection(Res.string.lab_tour_feedback_title, Res.string.lab_tour_feedback)
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(Res.string.lab_done)) } },
    )
}

@Composable
private fun LabTourSection(title: StringResource, body: StringResource) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SourceList(items: List<LabSource>, select: (LabSource) -> Unit) {
    items.forEach { SourceItem(it, select) }
}

@Composable
private fun SourceItem(item: LabSource, select: (LabSource) -> Unit) {
    DropdownMenuItem(text = { Text(item.name) }, onClick = { select(item) })
}

internal class LabSession(val map: LabMap, val scope: CoroutineScope, val bundled: Boolean = false) {
    private val lock = Mutex()
    var terrain by mutableStateOf(map.terrain)
        private set

    val modes get() = surfaceModes(bundled, terrain?.hasElevation == true,
        map.vector && terrain != null || terrain?.hasBuildings == true, terrain?.hasRoute == true)

    fun availableMode(mode: MapGraphicsMode) = if (mode in modes) mode else MapGraphicsMode.Perspective

    suspend fun prepareSurface() = lock.withLock {
        if (terrain != null) return@withLock
        val prepared = map.prepare?.invoke() ?: return@withLock
        currentCoroutineContext().ensureActive()
        terrain = prepared
    }
}

internal class LabPaneSession(val session: LabSession, scaleLimits: ClosedFloatingPointRange<Double>) {
    val renderer = MapRenderer()
    val config = session.map.config.withLabScaleLimits(scaleLimits)
}

@Composable
internal fun LabRunner(pane: LabPaneSession, pose: MapViewport, revision: Int, tap: (MapPoint) -> Unit,
    tiles: (Int) -> Unit, failure: (Int) -> Unit) {
    val handler by rememberUpdatedState(failure)
    val tapped by rememberUpdatedState(tap)
    val loaded by rememberUpdatedState(tiles)
    DisposableEffect(pane, revision) {
        val renderer = pane.renderer
        if (pane.session.map.vector) renderer.setVectorInspection(true)
        val job = pane.session.scope.launch {
            runLabPane(revision, { handler(it) }) {
                coroutineScope {
                    val config = pane.config.copy(initialViewport = pose, interactions = MapInteractions(
                        pan = false, zoom = false, expandMirPinTargets = true,
                    ))
                    renderer.setContent(revision, config, pane.session.map.layers)
                    launch {
                        var count = 0
                        renderer.events.collect {
                            if (it.generation != revision) return@collect
                            when (val event = it.event) {
                                is MapEvent.Unavailable -> handler(revision)
                                is MapEvent.Tap -> tapped(event.position)
                                is MapEvent.TileLoaded -> loaded(++count)
                                else -> Unit
                            }
                        }
                    }
                    renderer.run()
                }
            }
        }
        onDispose {
            job.cancel()
            if (pane.session.map.vector) renderer.setVectorInspection(false)
        }
    }
}


internal suspend fun runLabPane(revision: Int, failure: (Int) -> Unit, run: suspend () -> Unit) {
    try {
        run()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        failure(revision)
    }
}
