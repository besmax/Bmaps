/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import bes.max.bmaps.core.mapengine.MapPoint
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private const val WARMUP_NS = 1_000_000_000L
private const val MEASUREMENT_NS = 4_000_000_000L
private const val MAX_GAP_NS = 2_000_000_000L
private const val MAX_INTERVALS = 2_048

internal val labBenchmarkWorkloads: List<LabOptions> = buildList {
    fun stage(preset: MirLabPreset, density: MirLabDensity = MirLabDensity.N100) {
        add(LabOptions(density = density).choose(preset))
    }
    stage(MirLabPreset.RASTER_ONLY)
    stage(MirLabPreset.DENSE_POINTS, MirLabDensity.N10K)
    stage(MirLabPreset.DENSE_POINTS, MirLabDensity.N100K)
    stage(MirLabPreset.ANIMATED_CARDS)
    stage(MirLabPreset.PHOTOS)
    stage(MirLabPreset.CLUSTERS, MirLabDensity.N100K)
    stage(MirLabPreset.TRACK)
    stage(MirLabPreset.HYBRID_SELECTION)
    stage(MirLabPreset.EDITING)
    stage(MirLabPreset.SHOWCASE, MirLabDensity.N100K)
}

internal enum class LabBenchmarkStatus { COMPLETE, STOPPED, INTERRUPTED }

internal data class LabBenchmarkRow(
    val options: LabOptions,
    val samples: Int,
    val p50Nanos: Long,
    val p95Nanos: Long,
    val maxNanos: Long,
)

internal data class LabBenchmarkReport(
    val split: Boolean,
    val mir: Boolean,
    val status: LabBenchmarkStatus,
    val rows: List<LabBenchmarkRow>,
)

/** One shared Compose clock for the active workspace. Only fully sampled stages enter the report. */
internal class LabBenchmarkRun(
    private val state: LabWorkspaceState,
    private val onReplay: (Long?) -> Unit,
) {
    private val host = state.host.value
    private val split = state.split.value
    private val options = state.options.value
    private val playing = state.playing.value
    private val paused = state.objectsPaused.value
    private val animation = state.animationTime.longValue
    private val draft = state.draft.value
    private val edits = benchmarkEdits()
    private val hybridId = benchmarkSelection()
    private val rows = mutableListOf<LabBenchmarkRow>()
    private val intervals = LongArray(MAX_INTERVALS)
    private var count = 0
    private var lastFrame: Long? = null
    private var warmupStart = 0L
    private var measurementStart: Long? = null
    private var expectedViewport = host.viewport
    private var expectedSelection: Int? = null
    private var expectedDraft = draft
    private val workload get() = labBenchmarkWorkloads[rows.size]
    val step get() = rows.size + 1
    var report: LabBenchmarkReport? = null
        private set

    init {
        state.playing.value = false
        state.objectsPaused.value = true
        beginStage()
    }

    private fun beginStage() {
        count = 0
        warmupStart = lastFrame ?: 0L
        measurementStart = null
        state.options.value = workload
        applyTime(0L)
    }

    private fun applyTime(elapsedMillis: Long) {
        val preset = workload.preset
        expectedSelection = when {
            preset == MirLabPreset.HYBRID_SELECTION && elapsedMillis in 6_000L until 12_000L -> hybridId
            preset == MirLabPreset.SHOWCASE && elapsedMillis in 15_000L until 20_000L -> 6
            else -> null
        }
        val playback = MirLabPlayback(selectedId = expectedSelection, expandedId = expectedSelection)
        state.host.value = state.host.value.copy(playback = playback)
        state.animationTime.longValue = if (workload.animated) elapsedMillis else 0L
        if (preset == MirLabPreset.EDITING) {
            expectedDraft = edits[(elapsedMillis * edits.size / MirLabScene.PERIOD_MILLIS).toInt()]
            state.draft.value = expectedDraft
        }
        onReplay(elapsedMillis)
        expectedViewport = state.host.value.viewport
    }

    private fun matchesScript(): Boolean {
        val current = state.host.value
        return state.split.value == split && current.mir == host.mir && current.revision == host.revision &&
            (measurementStart == null || current.viewport == expectedViewport) &&
            state.options.value == workload && !state.playing.value && state.objectsPaused.value &&
            current.playback.selectedId == expectedSelection && current.playback.expandedId == expectedSelection &&
            state.draft.value === expectedDraft
    }

    fun advance(frameNanos: Long) {
        if (report != null) return
        if (!matchesScript()) {
            stop(interrupted = true)
            return
        }
        val previous = lastFrame
        lastFrame = frameNanos
        if (previous == null) {
            warmupStart = frameNanos
            return
        }
        val interval = frameNanos - previous
        if (frameNanos <= previous || interval !in 1..MAX_GAP_NS || count == MAX_INTERVALS) {
            stop(interrupted = true)
            return
        }
        val start = measurementStart
        if (start == null) {
            if (frameNanos - warmupStart >= WARMUP_NS) {
                // The edit toolbar can resize the panes during warm-up.
                applyTime(0L)
                measurementStart = frameNanos
            }
            return
        }
        intervals[count++] = interval
        val elapsed = frameNanos - start
        if (elapsed < MEASUREMENT_NS) {
            applyTime(elapsed * MirLabScene.PERIOD_MILLIS / MEASUREMENT_NS)
            return
        }
        intervals.sort(0, count)
        fun percentile(percent: Int) = intervals[(count * percent + 99) / 100 - 1]
        rows.add(LabBenchmarkRow(workload, count, percentile(50), percentile(95), intervals[count - 1]))
        if (rows.size == labBenchmarkWorkloads.size) finish(LabBenchmarkStatus.COMPLETE) else beginStage()
    }

    fun stop(interrupted: Boolean = false): LabBenchmarkReport =
        finish(if (interrupted) LabBenchmarkStatus.INTERRUPTED else LabBenchmarkStatus.STOPPED)

    private fun finish(status: LabBenchmarkStatus): LabBenchmarkReport {
        report?.let { return it }
        val result = LabBenchmarkReport(split, host.mir, status, rows.toList())
        report = result
        // A renderer rollback can change identity while the script is running.
        state.host.value = state.host.value.copy(viewport = host.viewport, playback = host.playback)
        state.options.value = options
        state.animationTime.longValue = animation
        state.draft.value = draft
        state.objectsPaused.value = paused
        state.playing.value = playing
        onReplay(null)
        return result
    }
}

private fun benchmarkEdits(): List<MirLabEdit> {
    val scene = MirLabScene(41, MirLabPreset.EDITING, MirLabDensity.N100)
    val start = MirLabEdit.from(scene).select(2)
    return List(16) { step ->
        val fraction = 1.0 - abs(step - 8) / 8.0
        start.beginMove().tap(MapPoint(.48 + .08 * fraction, .42 + .12 * fraction))
    }
}

private fun benchmarkSelection(): Int {
    val scene = MirLabScene(41, MirLabPreset.HYBRID_SELECTION, MirLabDensity.N100, animatePositions = false)
    val center = scene.cameraAt(9_000L).center
    return (0 until scene.objectCount).minBy { id ->
        val point = requireNotNull(scene.objectById(id, 0)).position
        abs(point.x - center.x) + abs(point.y - center.y)
    }
}

/** A non-null replay time owns the camera until the caller receives null and restores the host pose. */
@Composable
internal fun MirLabBenchmark(
    state: LabWorkspaceState,
    failed: Boolean = false,
    onReplay: (Long?) -> Unit,
) {
    var active by remember(state) { mutableStateOf<LabBenchmarkRun?>(null) }
    var results by remember(state) { mutableStateOf<LabBenchmarkReport?>(null) }
    val replay by rememberUpdatedState(onReplay)
    val run = active
    var step by remember(run) { mutableIntStateOf(1) }

    fun finish(session: LabBenchmarkRun, interrupted: Boolean) {
        if (active !== session) return
        results = session.stop(interrupted)
        active = null
    }

    // Install cleanup before the first click, including disposal before the next composition.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(state, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) active?.let { finish(it, interrupted = true) }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            active?.let { finish(it, interrupted = true) }
        }
    }
    if (run != null) {
        LaunchedEffect(run, failed) {
            while (!failed && run.report == null) {
                val nanos = withFrameNanos { it }
                run.advance(nanos)
                if (run.report == null) step = run.step
            }
            finish(run, interrupted = failed)
        }
    }

    TextButton(
        enabled = run != null || !failed,
        onClick = {
            val current = active
            if (current == null) active = LabBenchmarkRun(state) { replay(it) }
            else finish(current, interrupted = false)
        },
    ) {
        Text(if (run == null) stringResource(Res.string.lab_benchmark_start)
            else stringResource(Res.string.lab_benchmark_stop, step, labBenchmarkWorkloads.size))
    }
    results?.let { BenchmarkDialog(it) { results = null } }
}

@Composable
private fun BenchmarkDialog(report: LabBenchmarkReport, dismiss: () -> Unit) {
    val title = when (report.status) {
        LabBenchmarkStatus.COMPLETE -> Res.string.lab_benchmark_complete
        LabBenchmarkStatus.STOPPED -> Res.string.lab_benchmark_stopped
        LabBenchmarkStatus.INTERRUPTED -> Res.string.lab_benchmark_interrupted
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val pane = when {
                    report.split -> Res.string.lab_benchmark_shared
                    report.mir -> Res.string.lab_benchmark_mir
                    else -> Res.string.lab_benchmark_legacy
                }
                Text(stringResource(pane), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(Res.string.lab_benchmark_scope), style = MaterialTheme.typography.bodySmall)
                if (report.rows.isEmpty()) Text(stringResource(Res.string.lab_benchmark_empty))
                else BenchmarkRows(report.rows)
            }
        },
        confirmButton = { TextButton(dismiss) { Text(stringResource(Res.string.lab_done)) } },
    )
}

@Composable
private fun BenchmarkRows(rows: List<LabBenchmarkRow>) {
    for (row in rows) BenchmarkRow(row)
}

@Composable
private fun BenchmarkRow(row: LabBenchmarkRow) {
    val workload = row.options
    val name = when (workload.preset) {
        MirLabPreset.RASTER_ONLY -> Res.string.lab_raster
        MirLabPreset.DENSE_POINTS -> Res.string.lab_points
        MirLabPreset.ANIMATED_CARDS -> Res.string.lab_cards
        MirLabPreset.PHOTOS -> Res.string.lab_photos
        MirLabPreset.CLUSTERS -> Res.string.lab_clusters
        MirLabPreset.TRACK -> Res.string.lab_benchmark_track
        MirLabPreset.HYBRID_SELECTION -> Res.string.lab_hybrid
        MirLabPreset.EDITING -> Res.string.lab_benchmark_geometry
        MirLabPreset.SHOWCASE -> Res.string.lab_showcase
    }
    val label = when (workload.preset) {
        MirLabPreset.RASTER_ONLY, MirLabPreset.EDITING -> stringResource(name)
        else -> stringResource(Res.string.lab_benchmark_count, stringResource(name), workload.density.count)
    }
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text(
            stringResource(Res.string.lab_benchmark_intervals, row.samples,
                benchmarkMillis(row.p50Nanos), benchmarkMillis(row.p95Nanos), benchmarkMillis(row.maxNanos)),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun benchmarkMillis(nanos: Long): String {
    val tenths = ((nanos + 50_000L) / 100_000L).toInt()
    return stringResource(Res.string.lab_diag_decimal, tenths / 10, tenths % 10)
}
