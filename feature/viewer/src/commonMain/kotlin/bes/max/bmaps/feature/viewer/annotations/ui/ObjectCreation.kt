/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.ui

import bes.max.bmaps.feature.viewer.annotations.presentation.CalloutLocationState
import kotlinx.coroutines.flow.StateFlow
import bes.max.bmaps.core.mapengine.GeographicCoordinate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.feature.viewer.annotations.presentation.*
import bes.max.bmaps.feature.viewer.position.presentation.fixedDecimal
import bes.max.bmaps.feature.viewer.position.presentation.formatCoordinate
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreationSheet(
    create: (AnnotationKind) -> Unit,
    closeChooser: () -> Unit,
    panel: (Boolean) -> Unit,
    point: GeographicCoordinate?,
    location: StateFlow<CalloutLocationState>,
) {
    ModalBottomSheet(onDismissRequest = closeChooser) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (point == null) Text(stringResource(Res.string.add_map_object), style = MaterialTheme.typography.titleLarge)
            else {
                val place by location.collectAsStateWithLifecycle()
                val current = place.takeIf { it.coordinate == point }
                val text = current?.displayCoordinate?.let { formatCoordinate(it, current.format) }
                    ?: "WGS 84  ${fixedDecimal(point.latitude, 6)}, ${fixedDecimal(point.longitude, 6)}"
                PointHeader(text, current?.elevationMeters)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CreationTile(AnnotationKind.MARKER, Modifier.weight(1f), create)
                CreationTile(AnnotationKind.LINE, Modifier.weight(1f), create)
                CreationTile(AnnotationKind.POLYGON, Modifier.weight(1f), create)
            }
            if (point == null) {
                HorizontalDivider()
                TextButton(onClick = {
                    closeChooser()
                    panel(true)
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.annotations_title)) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun PointHeader(text: String, elevation: Double?) {
    val clipboard = LocalClipboardManager.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.titleMedium)
            elevation?.let { Text(stringResource(Res.string.position_elevation_value, fixedDecimal(it, 1))) }
        }
        TextButton({ clipboard.setText(AnnotatedString(text.removePrefix("WGS 84  "))) }) {
            Text(stringResource(Res.string.create_copy))
        }
    }
}

@Composable
private fun CreationTile(kind: AnnotationKind, modifier: Modifier, onCreate: (AnnotationKind) -> Unit) {
    val title = when (kind) {
        AnnotationKind.MARKER -> Res.string.create_marker
        AnnotationKind.LINE -> Res.string.create_line
        AnnotationKind.POLYGON -> Res.string.create_area
    }
    Surface(onClick = { onCreate(kind) }, modifier = modifier, shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ObjectSymbol(kind)
            Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun DiscardChanges(requestDiscard: (Boolean) -> Unit, cancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = { requestDiscard(false) },
        title = { Text(stringResource(Res.string.create_discard)) },
        confirmButton = { TextButton(cancel) { Text(stringResource(Res.string.create_discard_confirm)) } },
        dismissButton = { TextButton({ requestDiscard(false) }) { Text(stringResource(Res.string.create_keep)) } },
    )
}
