/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import bes.max.bmaps.feature.viewer.annotations.presentation.*
import bmaps.feature.viewer.generated.resources.*
import kotlin.math.roundToLong
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DrawingToolbar(
    drawing: DrawingCallbacks,
    state: AnnotationEditorState,
    modifier: Modifier,
    onAddCenter: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    val draft = state.draft ?: return
    val measurement = remember(draft.kind, draft.coordinates) { draft.drawingMeasurement() }
    val actions = state.drawingActions(onAddCenter != null)
    val replacing = state.replacingVertex != null
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(shape = RoundedCornerShape(18.dp), shadowElevation = 3.dp) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                DrawingSummary(measurement, draft.coordinates.size)
                if (replacing) {
                    Text(
                        stringResource(if (state.centerMode) Res.string.drawing_move_center else Res.string.drawing_move_tap),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                }
                state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        }
        Surface(shape = RoundedCornerShape(26.dp), shadowElevation = 6.dp) {
            Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.Center) {
                    DrawingMode(Res.string.drawing_tap, !state.centerMode, !state.busy) { drawing.centerMode(false) }
                    DrawingMode(Res.string.drawing_crosshair, state.centerMode, !state.busy) { drawing.centerMode(true) }
                }
                FlowRow(horizontalArrangement = Arrangement.Center) {
                    DrawingButton(Res.drawable.ic_drawing_cancel, Res.string.layers_cancel, !state.busy, onClick = onCancel)
                    DrawingButton(Res.drawable.ic_drawing_undo, Res.string.annotations_undo, actions.undo, onClick = drawing.undo)
                    DrawingButton(Res.drawable.ic_drawing_redo, Res.string.drawing_redo, actions.redo, onClick = drawing.redo)
                    if (state.centerMode) {
                        DrawingButton(
                            Res.drawable.ic_drawing_add,
                            if (replacing) Res.string.drawing_move_center else Res.string.drawing_add_center,
                            actions.addCenter,
                            primary = true,
                        ) { onAddCenter?.invoke() }
                    }
                    DrawingButton(
                        Res.drawable.ic_drawing_finish,
                        Res.string.annotations_finish,
                        actions.finish,
                        primary = !state.centerMode,
                    ) { drawing.properties(true) }
                }
            }
        }
    }
}

@Composable
private fun DrawingMode(label: StringResource, active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TextButton(
        onClick = { if (!active) onClick() },
        modifier = Modifier.semantics { selected = active },
        enabled = enabled,
        shape = CircleShape,
        colors = if (active) ButtonDefaults.textButtonColors(
            containerColor = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
        ) else ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
    ) { Text(stringResource(label)) }
}

@Composable
private fun DrawingButton(
    icon: DrawableResource,
    label: StringResource,
    enabled: Boolean,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    if (primary) {
        FilledIconButton(
            onClick,
            enabled = enabled,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) { Icon(painterResource(icon), stringResource(label)) }
    } else {
        IconButton(onClick, enabled = enabled) { Icon(painterResource(icon), stringResource(label)) }
    }
}

@Composable
private fun DrawingSummary(measurement: DrawingMeasurement, count: Int) {
    val length = if (measurement.meters < 1000) {
        stringResource(Res.string.drawing_meters, measurement.meters.roundToLong())
    } else {
        stringResource(Res.string.drawing_kilometers, hundredths(measurement.meters / 1000))
    }
    val area = measurement.squareMeters?.let {
        when {
            it < 10_000 -> stringResource(Res.string.drawing_square_meters, it.roundToLong())
            it < 1_000_000 -> stringResource(Res.string.drawing_hectares, hundredths(it / 10_000))
            else -> stringResource(Res.string.drawing_square_kilometers, hundredths(it / 1_000_000))
        }
    }
    val points = if (count == 1) stringResource(Res.string.drawing_one_point)
        else stringResource(Res.string.drawing_points, count)
    Text(
        listOfNotNull(area, length, points).joinToString("  ·  "),
        style = MaterialTheme.typography.labelLarge,
        textAlign = TextAlign.Center,
    )
}

private fun hundredths(value: Double): String {
    val scaled = (value * 100).roundToLong()
    return "${scaled / 100}.${(scaled % 100).toString().padStart(2, '0')}"
}
