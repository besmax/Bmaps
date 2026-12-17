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

const val mirLabEnabled = true

@Composable
fun MirLabEntry(open: () -> Unit) {
    OutlinedButton(open, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(stringResource(Res.string.lab_entry))
    }
}

@Composable
fun MirLabScreen(back: () -> Unit) {
    val model = metroViewModel<MirLabViewModel>()
    val sources by model.sources.collectAsStateWithLifecycle()
    val bundled = LabSource(null, stringResource(Res.string.lab_world))
    var source by remember { mutableStateOf(bundled) }
    var menu by remember { mutableStateOf(false) }
    var current by remember(source) { mutableStateOf<LabSession?>(null) }
    var failed by remember(source) { mutableStateOf(false) }
    LaunchedEffect(source) {
        try {
            model.withMap(source) { map ->
                coroutineScope {
                    current = LabSession(map, this)
                    awaitCancellation()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(back) { Text(stringResource(Res.string.lab_back)) }
                Box(Modifier.weight(1f)) {
                    TextButton({ menu = true }) { Text(source.name + " ▾", maxLines = 1) }
                    DropdownMenu(menu, { menu = false }) {
                        SourceList(listOf(bundled) + sources) { source = it; menu = false }
                    }
                }
            }
            val session = current
            if (session != null) key(session) { LabWorkspace(session) }
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (failed) Text(stringResource(Res.string.lab_failed)) else CircularProgressIndicator()
            }
        }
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

internal class LabSession(val map: LabMap, val scope: CoroutineScope)

@Composable
internal fun LabWorkspace(session: LabSession) {
    var host by remember { mutableStateOf(MirLabHost(viewport = session.map.config.initialViewport)) }
    val renderer = remember(host.revision) { RasterMapRenderer(host.mir) }
    val snapshot by renderer.camera.collectAsStateWithLifecycle()
    Button({ host = host.copy(viewport = snapshot?.viewport ?: host.viewport).switch() }) {
        Text(if (renderer.usesMir) "Mir → MapComposeMP" else "MapComposeMP → Mir")
    }
    LabRunner(session, renderer, host.viewport, host.revision) { host = host.failed(it) }
    RasterMap(renderer, Modifier.fillMaxSize())
}

@Composable
internal fun LabRunner(session: LabSession, renderer: RasterMapRenderer, pose: MapViewport, revision: Int, failure: (Int) -> Unit) {
    val handler by rememberUpdatedState(failure)
    DisposableEffect(session, renderer) {
        val job = session.scope.launch {
            renderer.setContent(revision, session.map.config.copy(initialViewport = pose), session.map.layers)
            launch { renderer.events.collect {
                if (it.event is MapEvent.Unavailable) handler(revision)
            } }
            renderer.run()
        }
        onDispose { job.cancel() }
    }
}

