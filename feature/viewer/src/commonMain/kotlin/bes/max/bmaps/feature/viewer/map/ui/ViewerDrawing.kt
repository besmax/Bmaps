/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.core.mapengine.integration.MapRenderer

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorState
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorViewModel
import bes.max.bmaps.feature.viewer.annotations.ui.DrawingToolbar
import bes.max.bmaps.feature.viewer.annotations.ui.icons.MovingMarkerIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import bes.max.bmaps.feature.viewer.position.presentation.PositionReadout
import bes.max.bmaps.feature.viewer.position.ui.ManualCoordinateDialog
import bes.max.bmaps.feature.viewer.position.ui.MapPositionOverlay
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun BoxScope.ViewerDrawing(
    model: AnnotationEditorViewModel,
    state: AnnotationEditorState,
    position: PositionReadout,
    camera: MapCameraSnapshot?,
    renderer: MapRenderer,
    landscape: Boolean,
    wide: Boolean,
) {
    val draft = state.draft ?: return
    val frame = camera?.takeIf { it.session == renderer.camera.value?.session && it.generation == renderer.camera.value?.generation }
    val center = frame?.let { it.pyramid.coordinateAt(it.viewport.center) }
    val bottom = Modifier.align(Alignment.BottomCenter).safeDrawingPadding()
        .padding(start = if (wide) 76.dp else 8.dp, end = 76.dp, bottom = 12.dp)
    if (draft.kind != AnnotationKind.MARKER) {
        DrawingToolbar(model, state, bottom, center?.let { point -> { model.addPoint(point) } }, { model.requestDiscard() })
        return
    }
    var manual by remember(draft.id) { mutableStateOf(false) }
    val entered = state.enteredPoint
    if (state.centerMode) {
        val color = Color((0xFF000000L or draft.color.drop(1).toLong(16)).toInt())
        var lifted by remember { mutableStateOf(false) }
        LaunchedEffect(center) {
            lifted = true
            kotlinx.coroutines.delay(100)
            lifted = false
        }
        val lift by animateFloatAsState(if (lifted) 12f else 0f)
        val description = stringResource(Res.string.create_marker)
        MovingMarkerIcon(
            draft.icon, color, moving = false, selected = false,
            modifier = Modifier.align(Alignment.Center).size(64.dp, 96.dp)
                .semantics { contentDescription = description }
                .graphicsLayer { translationY = -lift.dp.toPx() },
        )
    }
    if (manual && frame != null) {
        ManualCoordinateDialog(position.entry, frame.pyramid, { manual = false }) { coordinate ->
            val target = frame.pyramid.positionOf(coordinate)
            if (target != null) {
                manual = false
                model.manualPoint(coordinate)
                renderer.controller.seek(frame.session, frame.viewport.copy(center = target))
            }
        }
    }
    val target = entered?.let { frame?.pyramid?.positionOf(it) }
    val awaitingMove = entered != null && (target == null || target != frame?.viewport?.center)
    LaunchedEffect(entered, awaitingMove) {
        if (awaitingMove) {
            kotlinx.coroutines.delay(1000)
            // A superseded seek must never silently save the old camera center.
            manual = true
            model.manualPoint(null)
        }
    }
    val point = when {
        awaitingMove -> null
        state.centerMode -> entered ?: center
        else -> draft.coordinates.singleOrNull()
    }
    Column(bottom, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.centerMode) {
            Surface(shape = MaterialTheme.shapes.large, tonalElevation = 4.dp) {
                Row(Modifier.widthIn(max = 360.dp).clickable(enabled = !state.busy && frame != null) { manual = true }
                    .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    MapPositionOverlay(position, Modifier.weight(1f, fill = false), singleLine = landscape)
                    Icon(painterResource(Res.drawable.ic_edit), stringResource(Res.string.manual_position_title),
                        Modifier.padding(start = 8.dp).size(20.dp))
                }
            }
        }
        state.error?.let {
            Surface(shape = MaterialTheme.shapes.medium) {
                Text(stringResource(it), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
            }
        }
        Surface(shape = CircleShape, shadowElevation = 5.dp) {
            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ model.requestDiscard() }, enabled = !state.busy) {
                    Icon(painterResource(Res.drawable.ic_drawing_cancel), stringResource(Res.string.layers_cancel))
                }
                IconButton({ point?.let(model::markerProperties) }, enabled = !state.busy && point != null) {
                    Icon(painterResource(Res.drawable.ic_edit), stringResource(Res.string.annotations_edit))
                }
                Button(
                    onClick = {
                        if (state.newMarker && point != null) model.placeMarker(point) else model.save()
                    },
                    enabled = !state.busy && point != null,
                ) {
                    Text(stringResource(Res.string.create_save_marker))
                }
            }
        }
    }
}

internal data class MarkerSavedNotice(
    val id: String,
    override val message: String,
    override val actionLabel: String,
) : SnackbarVisuals {
    override val duration = SnackbarDuration.Short
    override val withDismissAction = false
}

@Composable
internal fun MarkerSavedBar(notice: MarkerSavedNotice, data: SnackbarData, repeat: (String) -> Unit) {
    Snackbar(Modifier.padding(12.dp), action = {
        TextButton(onClick = data::performAction) {
            Text(notice.actionLabel, color = MaterialTheme.colorScheme.inversePrimary)
        }
    }, dismissAction = {
        IconButton(onClick = {
            repeat(notice.id)
            data.dismiss()
        }) {
            Icon(painterResource(Res.drawable.ic_add_object), stringResource(Res.string.create_another))
        }
    }) { Text(notice.message) }
}
