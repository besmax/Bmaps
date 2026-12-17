/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import bes.max.bmaps.core.mapengine.MapMarkerStats
import bes.max.bmaps.core.mapengine.MapPresentationProfile
import bes.max.bmaps.core.mapengine.MapPresentationSource
import bes.max.bmaps.core.mapengine.MapPresentationTiming
import bes.max.bmaps.core.mapengine.RasterMapRenderer
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToLong

/** Use a negative [omitted] or [tiles] count when the caller has no value for that counter. */
@Composable
internal fun MirLabDiagnostics(
    stats: MapMarkerStats,
    omitted: Int,
    tiles: Int,
    modifier: Modifier = Modifier,
    renderer: RasterMapRenderer? = null,
    refreshRateHz: Double? = null,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val colors = MaterialTheme.colorScheme
    var visible by remember { mutableStateOf(false) }
    var timing by remember(lifecycle, visible) { mutableStateOf<MirLabFrameTiming?>(null) }
    var profile by remember(renderer, lifecycle, visible, refreshRateHz) { mutableStateOf<MapPresentationProfile?>(null) }

    LaunchedEffect(lifecycle, visible) {
        if (!visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val sampler = MirLabFrameSampler()
            try {
                while (isActive) {
                    sampler.recordFrame(withFrameNanos { it })?.let { timing = it }
                }
            } finally {
                timing = null
            }
        }
    }

    LaunchedEffect(renderer, lifecycle, visible, refreshRateHz) {
        if (renderer == null || !visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val capture = renderer.startPresentationProfiling(refreshRateHz)
            try {
                while (isActive && renderer.presentationCapture.value === capture) {
                    profile = renderer.presentationProfile()
                    delay(500L)
                }
            } finally {
                renderer.stopPresentationProfiling(capture)
                profile = null
            }
        }
    }

    Surface(
        modifier = modifier.widthIn(max = 320.dp).onVisibilityChanged(minFractionVisible = 0f) { visible = it },
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerHigh.copy(alpha = .97f),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.lab_diag_title), Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall)
            FrameClockDiagnostics(timing)
            if (renderer != null) {
                HorizontalDivider()
                PresentationDiagnostics(profile, renderer.usesMir)
            }
            HorizontalDivider()
            DiagnosticsCounters(stats, omitted, tiles)
            if (stats.nativeFallback) {
                Text(stringResource(Res.string.lab_diag_fallback), color = colors.tertiary,
                    style = MaterialTheme.typography.labelMedium)
            }
            Text(stringResource(Res.string.lab_diag_unavailable_metrics), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal data class MirLabPresentationRow(val label: StringResource, val timing: MapPresentationTiming?)

internal fun mirLabPresentationRows(profile: MapPresentationProfile?, mir: Boolean): List<MirLabPresentationRow> =
    buildList {
        add(MirLabPresentationRow(Res.string.lab_diag_actual_presentation, profile?.actualPresentation))
        if (mir) add(MirLabPresentationRow(Res.string.lab_diag_renderer_submission, profile?.submission))
        add(MirLabPresentationRow(Res.string.lab_diag_compose_draw, profile?.composeEstimate))
        add(MirLabPresentationRow(Res.string.lab_diag_input_presentation, profile?.inputToPresentation))
    }

@Composable
private fun PresentationDiagnostics(profile: MapPresentationProfile?, mir: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        profile?.refreshRateHz?.let { refreshRate ->
            Text(stringResource(Res.string.lab_diag_refresh_rate, decimalDisplay(refreshRate)),
                style = MaterialTheme.typography.labelSmall)
        }
        for (row in remember(profile, mir) { mirLabPresentationRows(profile, mir) }) {
            PresentationDiagnosticsRow(row)
        }
    }
}

@Composable
private fun PresentationDiagnosticsRow(row: MirLabPresentationRow) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        val source = when (row.timing?.source) {
            MapPresentationSource.AndroidSurfaceFlinger -> Res.string.lab_diag_source_surface_flinger
            MapPresentationSource.MetalDrawable -> Res.string.lab_diag_source_metal_drawable
            else -> null
        }
        val label = stringResource(row.label)
        Text(
            if (source == null) label else stringResource(Res.string.lab_diag_metric_source, label, stringResource(source)),
            style = MaterialTheme.typography.labelLarge,
        )
        val timing = row.timing
        if (timing == null) {
            Text(stringResource(Res.string.lab_diag_unknown_count), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DiagnosticsCount(Res.string.lab_diag_samples, timing.sampleCount)
                DiagnosticsMetric(Res.string.lab_diag_p95, decimalDisplay(timing.p95Millis))
                DiagnosticsMetric(Res.string.lab_diag_p99, decimalDisplay(timing.p99Millis))
                DiagnosticsMetric(Res.string.lab_diag_max_millis, decimalDisplay(timing.maxMillis))
                if (row.label == Res.string.lab_diag_actual_presentation) {
                    val missed = timing.missedDeadlinePercent
                    DiagnosticsMetric(Res.string.lab_diag_missed_slots,
                        if (missed == null) stringResource(Res.string.lab_diag_unknown_count) else decimalDisplay(missed))
                }
            }
        }
    }
}

@Composable
private fun FrameClockDiagnostics(timing: MirLabFrameTiming?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.lab_diag_frame_clock), style = MaterialTheme.typography.labelLarge)
        if (timing == null) {
            Text(stringResource(Res.string.lab_diag_sampling), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DiagnosticsMetric(Res.string.lab_diag_fps, decimalDisplay(timing.framesPerSecond))
                DiagnosticsMetric(Res.string.lab_diag_mean_interval, decimalDisplay(timing.meanFrameMillis))
                DiagnosticsMetric(Res.string.lab_diag_max_interval, decimalDisplay(timing.maxFrameMillis))
            }
        }
    }
}

@Composable
private fun DiagnosticsCounters(stats: MapMarkerStats, omitted: Int, tiles: Int) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        DiagnosticsCount(Res.string.lab_diag_loaded, stats.loaded)
        DiagnosticsCount(Res.string.lab_diag_visible, stats.visible)
        DiagnosticsCount(Res.string.lab_diag_native_planned, stats.nativeDrawn)
        DiagnosticsCount(Res.string.lab_diag_compose_admitted, stats.composeMarkers)
        DiagnosticsCount(Res.string.lab_diag_renderer_overflow, stats.overflow)
        DiagnosticsCount(Res.string.lab_diag_scene_omitted, omitted)
        DiagnosticsCount(Res.string.lab_diag_tiles, tiles)
    }
}

@Composable
private fun DiagnosticsCount(label: StringResource, count: Int) {
    DiagnosticsMetric(label, if (count < 0) stringResource(Res.string.lab_diag_unknown_count) else count.toString())
}

@Composable
private fun DiagnosticsMetric(label: StringResource, value: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun decimalDisplay(value: Double): String {
    val tenths = (value * 10).roundToLong()
    return stringResource(Res.string.lab_diag_decimal, tenths / 10, tenths % 10)
}

@Immutable
internal data class MirLabFrameTiming(val framesPerSecond: Double, val meanFrameMillis: Double, val maxFrameMillis: Double)

internal class MirLabFrameSampler(private val windowNanos: Long = 1_000_000_000L) {
    init { require(windowNanos > 0) }

    private var lastFrameNanos: Long? = null
    private var elapsedNanos = 0.0
    private var intervals = 0L
    private var maxIntervalNanos = 0L

    fun recordFrame(frameNanos: Long): MirLabFrameTiming? {
        val previous = lastFrameNanos
        lastFrameNanos = frameNanos
        if (previous == null || frameNanos == previous) return null
        val interval = frameNanos - previous
        if (frameNanos < previous || interval <= 0) {
            clearWindow()
            return null
        }

        intervals++
        elapsedNanos += interval
        maxIntervalNanos = maxOf(maxIntervalNanos, interval)
        if (elapsedNanos < windowNanos) return null

        val timing = MirLabFrameTiming(
            framesPerSecond = intervals * 1_000_000_000.0 / elapsedNanos,
            meanFrameMillis = elapsedNanos / intervals / 1_000_000.0,
            maxFrameMillis = maxIntervalNanos / 1_000_000.0,
        )
        clearWindow()
        return timing
    }

    private fun clearWindow() {
        elapsedNanos = 0.0
        intervals = 0
        maxIntervalNanos = 0
    }
}
