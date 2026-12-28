/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.ui

import bes.max.bmaps.feature.viewer.position.presentation.PositionReadout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MapCrosshair(modifier: Modifier = Modifier) {
    Canvas(modifier.size(28.dp)) {
        val inset = 4.dp.toPx()
        listOf(Color.White to 3.dp.toPx(), Color.Black to 1.dp.toPx()).forEach { (color, width) ->
            drawLine(
                color,
                Offset(inset, center.y),
                Offset(size.width - inset, center.y),
                width,
                StrokeCap.Square
            )
            drawLine(
                color,
                Offset(center.x, inset),
                Offset(center.x, size.height - inset),
                width,
                StrokeCap.Square
            )
        }
    }
}

@Composable
internal fun MapPositionOverlay(
    state: PositionReadout,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
) {
    val coordinateLabel = state.coordinates.text()
    val elevationLabel = state.elevation?.text()
    Surface(
        modifier.wrapContentWidth(), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.64f), tonalElevation = 3.dp
    ) {
        if (state.calculating) {
            Text(
                coordinateLabel,
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        } else if (singleLine) {
            Text(
                listOfNotNull(coordinateLabel, elevationLabel).joinToString("  ·  "),
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Column(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                val axes = state.axes
                if (axes != null) {
                    Text(axes.first.text(), style = MaterialTheme.typography.labelMedium)
                    Text(axes.second.text(), style = MaterialTheme.typography.labelMedium)
                } else {
                    Text(coordinateLabel, style = MaterialTheme.typography.labelMedium)
                }
                Text(elevationLabel ?: stringResource(Res.string.position_elevation_missing),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun PositionReadout.Label.text(): String =
    if (value == null) stringResource(resource) else stringResource(resource, value)
