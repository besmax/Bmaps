/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.feature.viewer.annotations.presentation.*
import bmaps.feature.viewer.generated.resources.*
import kotlinx.collections.immutable.ImmutableList
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MapObjectsScreen(
    initial: AnnotationKind,
    rows: ImmutableList<BrowserObject>,
    busy: Boolean,
    hasCamera: Boolean,
    status: @Composable () -> Unit,
    onBack: () -> Unit,
    onAdd: (() -> Unit)?,
    onSelect: (BrowserObject) -> Unit,
    follow: ((String) -> Unit)?,
    followLine: ((String) -> Unit)?,
) {
    var filter by rememberSaveable { mutableStateOf<String?>(initial.name) }
    var query by rememberSaveable { mutableStateOf("") }
    var nearby by rememberSaveable { mutableStateOf(false) }
    val kind = filter?.let { AnnotationKind.valueOf(it) }
    val results = remember(rows, query, kind, nearby, hasCamera) {
        rows.filteredObjects(kind, query, nearby && hasCamera)
    }
    val list = rememberLazyListState()
    LaunchedEffect(query, kind, nearby) { list.scrollToItem(0) }
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                BrowserHeader(onBack, onAdd, busy)
                LazyColumn(Modifier.fillMaxWidth(), state = list) {
                    item {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            placeholder = { Text(stringResource(Res.string.browser_search)) })
                        BrowserFilters(kind, { filter = it?.name }, nearby && hasCamera, hasCamera) { nearby = !nearby }
                        status()
                        if (results.isEmpty()) Text(stringResource(Res.string.browser_empty))
                    }
                    items(results, key = { it.key }) { item ->
                        val start = when {
                            item.route != null -> follow
                            item.kind == AnnotationKind.LINE -> followLine
                            else -> null
                        }
                        ObjectResult(item, busy, hasCamera, onSelect, start)
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserHeader(back: () -> Unit, add: (() -> Unit)?, busy: Boolean) {
    val label = stringResource(Res.string.browser_back)
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(back, Modifier.semantics { contentDescription = label }) {
            Text("←", style = MaterialTheme.typography.titleLarge)
        }
        Text(stringResource(Res.string.annotations_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (add != null) BrowserAddButton(!busy, add)
    }
}

@Composable
private fun BrowserFilters(
    kind: AnnotationKind?,
    select: (AnnotationKind?) -> Unit,
    nearby: Boolean,
    enabled: Boolean,
    toggle: () -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(kind == null, { select(null) }, { Text(stringResource(Res.string.browser_all)) })
        AnnotationKind.entries.forEach { option ->
            FilterChip(kind == option, { select(option) }, { Text(stringResource(option.browserLabel())) })
        }
    }
    Row(Modifier.fillMaxWidth().toggleable(nearby, enabled = enabled, role = Role.Checkbox) { toggle() }.heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(nearby, onCheckedChange = null, enabled = enabled)
        Text(stringResource(Res.string.browser_near))
    }
}

@Composable
private fun ObjectResult(
    item: BrowserObject,
    busy: Boolean,
    hasCamera: Boolean,
    select: (BrowserObject) -> Unit,
    start: ((String) -> Unit)?,
) {
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = !busy) { select(item) }.padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ObjectSymbol(item.kind)
            Column {
                val label = stringResource(item.kind.browserLabel())
                Text(item.name.ifBlank { label }, style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val details = (item.route?.vertices ?: item.linePoints)?.let {
                    stringResource(Res.string.track_route_summary, item.route?.segments ?: 1, it)
                }
                val location = if (hasCamera) stringResource(
                    if (item.inView) Res.string.browser_inside else Res.string.browser_outside
                ) else null
                Text(listOfNotNull(label, details, location).joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (start != null) TextButton({ start(item.id) }, enabled = !busy) {
            Text(stringResource(Res.string.track_start))
        }
    }
}
