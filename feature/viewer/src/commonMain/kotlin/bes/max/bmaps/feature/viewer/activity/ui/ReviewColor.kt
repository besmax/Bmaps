/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.ui

import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.overlay.MapStroke
import bes.max.bmaps.core.mapengine.overlay.MapStrokeStyle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.feature.viewer.activity.presentation.*
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ReviewColorControls(series: ReviewSeries, mode: TrackColor, select: (TrackColor) -> Unit) {
    val grade = mode == TrackColor.Grade && series.supportsGrade
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(mode == TrackColor.Measurement,
            { select(if (mode == TrackColor.Measurement) TrackColor.Plain else TrackColor.Measurement) },
            { Text(stringResource(Res.string.history_track_color)) })
        if (series.supportsGrade) FilterChip(grade,
            { select(if (grade) TrackColor.Plain else TrackColor.Grade) },
            { Text(stringResource(Res.string.history_track_grade)) })
    }
    remember(series, mode) { series.colorScale(mode) }?.let { scale ->
        Text(stringResource(Res.string.history_track_scale, reviewNumber(scale.low), reviewNumber(scale.high),
            scale.unit), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun rememberReviewPaths(state: ReviewState, pyramid: TilePyramid?): List<MapPath> {
    val plain = remember(state.recorded, state.planned, pyramid) {
        TrackMapLayer.paths(TrackState(planned = state.planned, recorded = state.recorded), pyramid)
            .map { it.copy(clickable = it.id.startsWith("track:recorded:")) }
    }
    val series = state.series.getOrNull(state.selectedSeries)
    val mode = state.trackColor
    if (mode == TrackColor.Plain || pyramid == null || series == null || series.points.isEmpty()) return plain
    var paths by remember(plain, state.recorded, state.positions, series, mode, pyramid) { mutableStateOf(plain) }
    LaunchedEffect(plain, state.recorded, state.positions, series, mode, pyramid) {
        paths = withContext(Dispatchers.Default) {
            val style = MapStrokeStyle(7.0, 0xff2258ed.toInt(), 0xff00b88a.toInt(), 0xffed3d2c.toInt(), 0xff858b95.toInt())
            val scale = series.colorScale(mode) ?: return@withContext plain
            val values = scale.edges(state.positions)
            ensureActive()
            plain.filterNot { it.clickable } + TrackMapLayer.measured(state.recorded, pyramid, values).map {
                MapStroke.measured(it.path, it.values, style)
            }
        }
    }
    return paths
}
