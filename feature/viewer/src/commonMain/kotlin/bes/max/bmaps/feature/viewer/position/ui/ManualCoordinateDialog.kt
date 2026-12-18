/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.feature.viewer.position.presentation.*
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ManualCoordinateDialog(
    position: MapPositionState,
    pyramid: TilePyramid,
    onDismiss: () -> Unit,
    onConfirm: (GeographicCoordinate) -> Unit,
) {
    val preferences = position.preferences
    val entry = remember(preferences?.defaultCoordinateSystem, preferences?.coordinateFormat) {
        preferences?.let { CoordinateEntry(CoordinateSystemId(it.defaultCoordinateSystem), it.coordinateFormat) }
    }
    if (entry == null || !entry.supported) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.manual_position_title)) },
            text = {
                Text(stringResource(if (entry == null) Res.string.position_preferences_unavailable
                    else Res.string.position_coordinates_unsupported))
            },
            confirmButton = { CancelPositionButton(onDismiss) },
        )
        return
    }

    val model = metroViewModel<ManualCoordinateViewModel>()
    key(entry, pyramid) {
        val initial = remember { position.displayCoordinate?.takeIf { it.coordinateSystem == entry.system } }
        val axes = initial?.let { formatCoordinateAxes(it, entry.format) }
        var first by remember { mutableStateOf(axes?.first.orEmpty()) }
        var second by remember { mutableStateOf(axes?.second.orEmpty()) }
        var error by remember { mutableStateOf<StringResource?>(null) }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val confirm by rememberUpdatedState(onConfirm)
        val input = remember(first, second) { entry.parse(first, second, initial) }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.manual_position_title)) },
            text = {
                PositionFields(entry, first, second, busy, error, onInvalidPaste = {
                    error = Res.string.manual_position_bad_clipboard
                }) { a, b ->
                    first = a
                    second = b
                    error = null
                }
            },
            dismissButton = { CancelPositionButton(onDismiss) },
            confirmButton = {
                Button(
                    enabled = !busy && error == null,
                    onClick = {
                        if (busy) return@Button
                        if (input == null) {
                            error = Res.string.manual_position_invalid
                            return@Button
                        }
                        busy = true
                        scope.launch {
                            val result = try {
                                model.resolve(input, pyramid)
                            } finally {
                                busy = false
                            }
                            ensureActive()
                            when (result) {
                                is PositionResolution.Found -> confirm(result.point)
                                is PositionResolution.Error -> error = result.message
                            }
                        }
                    },
                ) { Text(stringResource(Res.string.manual_position_apply)) }
            },
        )
    }
}

@Composable
private fun CancelPositionButton(onDismiss: () -> Unit) {
    TextButton(onClick = onDismiss) { Text(stringResource(Res.string.manual_position_cancel)) }
}

@Suppress("DEPRECATION")
@Composable
private fun PositionFields(
    entry: CoordinateEntry,
    first: String,
    second: String,
    busy: Boolean,
    error: StringResource?,
    onInvalidPaste: () -> Unit,
    onChange: (String, String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val example = remember(entry) {
        formatCoordinate(ProjectedCoordinate(32.75, 12.5, entry.system), entry.format).orEmpty()
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(Res.string.manual_position_example, entry.system.value, example),
            style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = first,
            onValueChange = { onChange(it, second) },
            enabled = !busy,
            singleLine = true,
            label = { Text(stringResource(if (entry.metric) Res.string.manual_position_x else Res.string.manual_position_latitude)) },
        )
        OutlinedTextField(
            value = second,
            onValueChange = { onChange(first, it) },
            enabled = !busy,
            singleLine = true,
            label = { Text(stringResource(if (entry.metric) Res.string.manual_position_y else Res.string.manual_position_longitude)) },
        )
        TextButton(enabled = !busy, onClick = {
            val text = try {
                clipboard.getText()?.text
            } catch (_: Exception) {
                null
            }
            val axes = text?.let(entry::splitPair)
            if (axes == null) onInvalidPaste() else onChange(axes.first, axes.second)
        }) { Text(stringResource(Res.string.manual_position_paste)) }
        if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
    }
}
