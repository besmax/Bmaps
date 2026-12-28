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
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorState
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationFileState
import bes.max.bmaps.feature.viewer.annotations.presentation.MapObjectsState
import bes.max.bmaps.feature.viewer.annotations.ui.icons.MarkerIcon
import bes.max.bmaps.feature.viewer.annotations.ui.icons.MarkerIcons
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AnnotationEditorContent(
    actions: AnnotationDialogActions,
    state: AnnotationEditorState,
    location: StateFlow<CalloutLocationState>,
    fileState: AnnotationFileState,
    cancelFile: () -> Unit,
    share: (String) -> Unit,
    objects: MapObjectsState,
    objectActions: MapObjectsActions,
) {
    if (state.choosing) CreationSheet(actions.create, actions.closeChooser, actions.browser.panel, state.pressedPoint, location)
    if (state.panel) AnnotationManagerDialog(actions.browser, state, cancelFile, fileState, objects, objectActions)
    state.activeObject?.takeIf { state.objectUi(it.id)?.deleteConfirmation == true }?.let {
        SelectionDeleteDialog(it, state.busy, actions.confirmDelete, actions.delete)
    }
    state.draft?.takeIf { state.propertiesOpen && !state.discardRequested }?.let { DraftPropertiesDialog(actions.draft, state, it) }
    if (state.geoJsonOpen) GeoJsonDialog(
        actions.geoJson, actions.geoJsonText, actions.importAnnotations, state, share, fileState,
    )
    if (state.discardRequested) DiscardChanges(actions.requestDiscard, actions.cancel)
}

@Composable
private fun SelectionDeleteDialog(
    annotation: Annotation,
    busy: Boolean,
    confirmDelete: (String, Boolean) -> Unit,
    delete: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { confirmDelete(annotation.id, false) },
        title = { Text(stringResource(Res.string.annotations_delete)) },
        text = {
            Text(
                stringResource(
                    Res.string.annotations_delete_confirm,
                    annotation.name.ifBlank { stringResource(annotation.kind.label()) })
            )
        },
        confirmButton = {
            TextButton({ delete(annotation.id) }, enabled = !busy) {
                Text(
                    stringResource(Res.string.annotations_delete)
                )
            }
        },
        dismissButton = {
            TextButton(
                { confirmDelete(annotation.id, false) },
                enabled = !busy
            ) { Text(stringResource(Res.string.layers_cancel)) }
        },
    )
}

@Composable
private fun DraftPropertiesDialog(
    actions: DraftActions,
    state: AnnotationEditorState,
    draft: Annotation
) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) actions.properties(false) },
        title = { Text(stringResource(draft.kind.label())) },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    draft.name,
                    actions.name,
                    label = { Text(stringResource(Res.string.annotations_name)) },
                    enabled = !state.busy,
                    singleLine = true
                )
                OutlinedTextField(
                    draft.description,
                    actions.description,
                    label = { Text(stringResource(Res.string.annotations_description)) },
                    enabled = !state.busy
                )
                AnnotationColorPicker(draft.color, !state.busy, actions.color)
                if (draft.kind == AnnotationKind.MARKER) AnnotationIconPicker(draft.icon, !state.busy, actions.icon)
                TextButton(
                    { actions.properties(false) },
                    enabled = !state.busy
                ) { Text(stringResource(Res.string.annotations_draw)) }
                AnnotationVertexList(actions, state, draft)
                TextButton(actions.undo, enabled = state.history.isNotEmpty() && !state.busy) {
                    Text(
                        stringResource(Res.string.annotations_undo)
                    )
                }
                state.error?.let {
                    Text(
                        stringResource(it),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                actions.save,
                enabled = !state.busy
            ) { Text(stringResource(Res.string.layers_save)) }
        },
        dismissButton = {
            TextButton(
                { actions.requestDiscard() },
                enabled = !state.busy
            ) { Text(stringResource(Res.string.layers_cancel)) }
        },
    )
}

@Composable
private fun AnnotationColorPicker(
    selected: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    Text(stringResource(Res.string.annotations_color))
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            "#E53935",
            "#FB8C00",
            "#FDD835",
            "#43A047",
            "#1E88E5",
            "#8E24AA",
            "#212121",
            "#FFFFFF"
        ).forEach { color ->
            FilterChip(
                selected.equals(color, ignoreCase = true),
                { onSelect(color) },
                enabled = enabled,
                label = {
                    Text(
                        color,
                        color = if (color == "#FFFFFF") MaterialTheme.colorScheme.onSurface else Color(
                            (0xFF000000L or color.drop(1).toLong(16)).toInt()
                        )
                    )
                })
        }
    }
}

@Composable
private fun AnnotationIconPicker(
    selected: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    Text(stringResource(Res.string.annotations_icon))
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        MarkerIcons.entries.forEach { icon ->
            FilterChip(
                selected == icon.id, { onSelect(icon.id) }, enabled = enabled,
                label = { Text(stringResource(icon.label)) },
                leadingIcon = {
                    MarkerIcon(
                        icon.id,
                        MaterialTheme.colorScheme.primary,
                        stringResource(icon.label),
                        Modifier.size(24.dp)
                    )
                })
        }
    }
}

@Composable
private fun AnnotationVertexList(
    actions: DraftActions,
    state: AnnotationEditorState,
    draft: Annotation
) {
    draft.coordinates.forEachIndexed { index, coordinate ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${index + 1}: ${coordinate.latitude}, ${coordinate.longitude}",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall
            )
            TextButton({ actions.replaceVertex(index) }, enabled = !state.busy) {
                Text(
                    stringResource(
                        Res.string.annotations_move
                    )
                )
            }
            TextButton({ actions.removeVertex(index) }, enabled = !state.busy) {
                Text(
                    stringResource(
                        Res.string.annotations_remove
                    )
                )
            }
        }
    }
}

@Composable
private fun GeoJsonDialog(
    close: (Boolean) -> Unit,
    change: (String) -> Unit,
    importAnnotations: () -> Unit,
    state: AnnotationEditorState,
    share: (String) -> Unit,
    fileState: AnnotationFileState,
) {
    AlertDialog(
        onDismissRequest = { close(false) },
        title = { Text(stringResource(if (state.geoJsonExport) Res.string.annotations_export else Res.string.annotations_import)) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Text(stringResource(if (state.geoJsonExport) Res.string.annotations_export_hint else Res.string.annotations_import_hint))
                if (state.geoJsonExport) {
                    TextButton(
                        { share(state.geoJson) },
                        enabled = !fileState.busy
                    ) { Text(stringResource(Res.string.annotations_share_file)) }
                    fileState.error?.let {
                        Text(
                            stringResource(it),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    SelectionContainer { Text(state.geoJson) }
                } else {
                    OutlinedTextField(
                        state.geoJson,
                        change,
                        enabled = !state.busy,
                        label = { Text(stringResource(Res.string.annotations_geojson)) })
                }
                state.error?.let {
                    Text(
                        stringResource(it),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                if (state.geoJsonExport) ({ close(false) }) else importAnnotations,
                enabled = !state.busy
            ) {
                Text(stringResource(if (state.geoJsonExport) Res.string.viewer_done else Res.string.annotations_import))
            }
        },
        dismissButton = {
            if (!state.geoJsonExport) TextButton(
                { close(false) },
                enabled = !state.busy
            ) { Text(stringResource(Res.string.layers_cancel)) }
        },
    )
}

internal fun AnnotationKind.label() = when (this) {
    AnnotationKind.MARKER -> Res.string.annotations_markers
    AnnotationKind.LINE -> Res.string.annotations_lines
    AnnotationKind.POLYGON -> Res.string.annotations_polygons
}
