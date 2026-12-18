/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.feature.viewer.annotations.presentation.*
import bmaps.feature.viewer.generated.resources.*
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnnotationManagerDialog(
    model: AnnotationEditorViewModel,
    state: AnnotationEditorState,
    fileModel: AnnotationFileViewModel,
    fileState: AnnotationFileState,
    objects: MapObjectsState,
    objectActions: MapObjectsActions,
) {
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = state.busy || objects.busy || fileState.busy
    val add = objectActions.onAdd?.takeIf { objects.hasPackage }?.let { open ->
        {
            model.panel(false)
            open()
        }
    }
    val status: @Composable () -> Unit = {
        if (objects.loading || fileState.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (fileState.busy) TextButton(fileModel::cancel) { Text(stringResource(Res.string.layers_cancel)) }
        fileState.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        val error = when {
            state.catalogFailed -> Res.string.annotations_cluster_unavailable
            state.catalogTooMany -> Res.string.annotations_cluster_too_many
            else -> state.error
        }
        error?.let {
            Text(stringResource(it), color = MaterialTheme.colorScheme.error)
            TextButton(model::retry) { Text(stringResource(Res.string.viewer_retry)) }
        }
        if (!state.catalogReady && objects.hasPackage) {
            Text(stringResource(Res.string.browser_partial))
            if (state.truncated) Text(stringResource(Res.string.annotations_truncated))
        }
        objects.routeError?.let {
            Text(stringResource(it), color = MaterialTheme.colorScheme.error)
            TextButton(objectActions.refresh) { Text(stringResource(Res.string.viewer_retry)) }
        }
    }
    val selected = category
    if (selected != null) {
        // Filter against the view the user opened, even if a camera animation is still running.
        val camera = remember(selected, objectActions.camera?.session, objectActions.camera?.generation) {
            objectActions.camera
        }
        val rows by produceState<ImmutableList<BrowserObject>?>(null, state.source, objects.mapLines,
            objects.catalogRoutes, camera) {
            value = withContext(Dispatchers.Default) { state.browserObjects(objects, camera) }
        }
        MapObjectsScreen(AnnotationKind.valueOf(selected), rows ?: persistentListOf(), busy, camera != null,
            status = {
                if (rows == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                status()
            },
            onBack = { category = null }, onAdd = add,
            onSelect = { item ->
                model.visibility(item.kind, true)
                if (item.route != null) objectActions.select(item.id)
                else {
                    model.select(item.id)
                    objectActions.onLocate(item.id)
                }
            },
            follow = objectActions.follow, followLine = objectActions.followLine)
        return
    }
    val counts = remember(state.source) { state.source.groupingBy { it.kind }.eachCount() }
    ModalBottomSheet(onDismissRequest = { model.panel(false) }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(stringResource(Res.string.annotations_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 16.dp))
            state.layers.forEach { layer ->
                val extra = if (layer.kind == AnnotationKind.LINE) objects.catalogRoutes.size else 0
                ObjectCategory(layer.kind, (counts[layer.kind] ?: 0) + extra, layer.visible,
                    { category = layer.kind.name }, { model.visibility(layer.kind, !layer.visible) })
            }
            status()
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                ImportMenu(!busy, objectActions.pick, objectActions.beginImport)
                TextButton(model::exportGeoJson, enabled = !busy && objects.hasPackage) {
                    Text(stringResource(Res.string.browser_export))
                }
                Spacer(Modifier.weight(1f))
                if (add != null) BrowserAddButton(!busy, add)
            }
        }
    }
}

internal fun AnnotationKind.browserLabel() = when (this) {
    AnnotationKind.LINE -> Res.string.objects_routes
    AnnotationKind.POLYGON -> Res.string.browser_areas
    AnnotationKind.MARKER -> Res.string.annotations_markers
}

@Composable
internal fun BrowserAddButton(enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(Res.string.annotations_add)
    FilledIconButton(onClick, enabled = enabled, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        Text("+", style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun ImportMenu(enabled: Boolean, pick: () -> Unit, paste: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton({ expanded = true }, enabled = enabled) { Text(stringResource(Res.string.browser_import)) }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem({ Text(stringResource(Res.string.annotations_pick_file)) }, {
                expanded = false
                pick()
            })
            DropdownMenuItem({ Text(stringResource(Res.string.browser_paste)) }, {
                expanded = false
                paste()
            })
        }
    }
}

@Composable
private fun ObjectCategory(kind: AnnotationKind, count: Int, visible: Boolean, open: () -> Unit, toggle: () -> Unit) {
    val title = stringResource(kind.browserLabel())
    val label = stringResource(if (visible) Res.string.browser_hide else Res.string.browser_show, title)
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = open).heightIn(min = 64.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ObjectSymbol(kind)
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(count.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("›", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(end = 12.dp))
        }
        VerticalDivider(Modifier.height(24.dp))
        IconButton(toggle, Modifier.semantics { contentDescription = label }) {
            val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (visible) 1f else .45f)
            Canvas(Modifier.size(22.dp)) {
                drawOval(tint, Offset(0f, size.height * .2f), size.copy(height = size.height * .6f), style = Stroke(2.dp.toPx()))
                drawCircle(tint, 3.dp.toPx())
                if (!visible) drawLine(tint, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx())
            }
        }
    }
}

@Composable
internal fun ObjectSymbol(kind: AnnotationKind) {
    val tint = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(24.dp)) {
        val stroke = 2.dp.toPx()
        when (kind) {
            AnnotationKind.MARKER -> {
                val pin = Offset(center.x, 8.dp.toPx())
                drawCircle(tint, 6.dp.toPx(), pin, style = Stroke(stroke))
                drawLine(tint, Offset(center.x, 14.dp.toPx()), Offset(center.x, 23.dp.toPx()), stroke)
            }
            AnnotationKind.LINE -> {
                val a = Offset(4.dp.toPx(), 19.dp.toPx())
                val b = Offset(20.dp.toPx(), 5.dp.toPx())
                drawLine(tint, a, b, stroke)
                drawCircle(tint, 3.dp.toPx(), a)
                drawCircle(tint, 3.dp.toPx(), b)
            }
            AnnotationKind.POLYGON -> {
                drawCircle(tint.copy(alpha = .2f), 10.dp.toPx())
                drawCircle(tint, 10.dp.toPx(), style = Stroke(stroke))
            }
        }
    }
}
