/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapMarkerMode
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MirLabBenchmarkTest {
    private val initial = MapViewport(MapPoint(.41, .32), 3.5)

    @Test
    fun scriptCoversEveryPresetAndIncludesBothDenseLoadsInFixedOrder() {
        assertEquals(
            listOf("raster-only", "dense-points", "dense-points", "animated-cards", "photos", "clusters",
                "track", "hybrid-selection", "editing", "showcase"),
            labBenchmarkWorkloads.map { it.preset.id },
        )
        assertEquals(MirLabPreset.entries.toSet(), labBenchmarkWorkloads.map { it.preset }.toSet())
        assertEquals(listOf(10_000, 100_000), labBenchmarkWorkloads
            .filter { it.preset == MirLabPreset.DENSE_POINTS }.map { it.density.count })
        assertEquals(100_000, labBenchmarkWorkloads.single { it.preset == MirLabPreset.CLUSTERS }.density.count)
        assertEquals(100_000, labBenchmarkWorkloads.last().density.count)
        assertEquals(listOf(MirLabPreset.CLUSTERS), labBenchmarkWorkloads.filter { it.cluster }.map { it.preset })
        assertTrue(labBenchmarkWorkloads.all { !it.stats && it.mode == MapMarkerMode.Hybrid })
    }

    @Test
    fun singleAndSplitUseTheSameScriptAndOneClockSeriesPerWorkload() {
        fun replay(split: Boolean, mir: Boolean): List<Long?> {
            val state = LabWorkspaceState(initial)
            state.split.value = split
            state.host.value = state.host.value.copy(mir = mir)
            val poses = mutableListOf<Long?>()
            val run = LabBenchmarkRun(state) { poses.add(it) }
            for (step in labBenchmarkWorkloads.indices) {
                val options = labBenchmarkWorkloads[step]
                assertEquals(options, state.options.value)
                val start = step * 5_000L
                for (offset in 0L..5_000L step 100L) {
                    if (step > 0 && offset == 0L) continue
                    run.advance((start + offset) * 1_000_000L)
                    if (offset in 0L..1_000L) assertEquals(0L, poses.last())
                    if (offset == 2_500L) {
                        assertEquals(9_000L, poses.last())
                        when (options.preset) {
                            MirLabPreset.TRACK -> assertEquals(9_000L, state.animationTime.longValue)
                            MirLabPreset.HYBRID_SELECTION -> assertTrue(state.host.value.playback.expandedId != null)
                            MirLabPreset.EDITING -> assertTrue(state.draft.value.canUndo)
                            else -> Unit
                        }
                    }
                }
            }
            val result = requireNotNull(run.report)
            assertEquals(LabBenchmarkStatus.COMPLETE, result.status)
            assertEquals(split, result.split)
            assertEquals(mir, result.mir)
            assertEquals(labBenchmarkWorkloads, result.rows.map { it.options })
            assertTrue(result.rows.all { it.samples == 40 && it.p50Nanos == 100_000_000L && it.p95Nanos == 100_000_000L })
            assertNull(poses.last())
            assertEquals(1, poses.count { it == null })
            return poses
        }
        val single = replay(split = false, mir = true)
        assertEquals(single, replay(split = false, mir = false))
        assertEquals(single, replay(split = true, mir = true))
    }

    @Test
    fun warmupIsDiscardedAndPercentilesUseObservedIntervalsIncludingSlowFrames() {
        val state = LabWorkspaceState(initial)
        val run = LabBenchmarkRun(state) {}
        var millis = 0L
        fun advance(delta: Long) {
            millis += delta
            run.advance(millis * 1_000_000L)
        }
        advance(0)
        advance(750)
        advance(250)
        repeat(18) { advance(180) }
        advance(300)
        advance(460)
        val result = run.stop()
        val row = result.rows.single()
        assertEquals(LabBenchmarkStatus.STOPPED, result.status)
        assertEquals(20, row.samples)
        assertEquals(180_000_000L, row.p50Nanos)
        assertEquals(300_000_000L, row.p95Nanos)
        assertEquals(460_000_000L, row.maxNanos)
    }

    @Test
    fun stopRestoresTheDraftPoseSelectionAndIndependentClocksExactlyOnce() {
        val state = LabWorkspaceState(initial)
        val draft = state.draft.value.select(1).beginMove()
        val options = LabOptions(preset = MirLabPreset.EDITING, density = MirLabDensity.N50K, stats = true)
        val host = state.host.value.copy(playback = MirLabPlayback(700L, selectedId = 4, expandedId = 4))
        state.host.value = host
        state.draft.value = draft
        state.options.value = options
        state.animationTime.longValue = 812L
        state.playing.value = true
        var restored = 0
        val run = LabBenchmarkRun(state) { if (it == null) restored++ }
        assertFalse(state.playing.value)
        assertTrue(state.objectsPaused.value)
        assertNull(state.host.value.playback.selectedId)
        assertNotEquals(options, state.options.value)
        state.host.value = state.host.value.copy(viewport = MapViewport())
        val result = run.stop()
        assertTrue(result.rows.isEmpty())
        assertEquals(host, state.host.value)
        assertEquals(options, state.options.value)
        assertSame(draft, state.draft.value)
        assertEquals(812L, state.animationTime.longValue)
        assertTrue(state.playing.value)
        assertFalse(state.objectsPaused.value)
        assertSame(result, run.stop())
        run.advance(50L)
        assertEquals(1, restored)
    }

    @Test
    fun invalidTimelinesAndChangedWorkloadsNeverProduceACompletedRow() {
        for (next in listOf(0L, -1L, 3_000_000_000L)) {
            val run = LabBenchmarkRun(LabWorkspaceState(initial)) {}
            run.advance(0L)
            run.advance(next)
            assertEquals(LabBenchmarkStatus.INTERRUPTED, run.report?.status)
            assertTrue(requireNotNull(run.report).rows.isEmpty())
        }
        val state = LabWorkspaceState(initial)
        val run = LabBenchmarkRun(state) {}
        state.options.value = state.options.value.copy(cluster = true)
        run.advance(1L)
        assertEquals(LabBenchmarkStatus.INTERRUPTED, run.report?.status)
    }

    @Test
    fun aRendererChangeAbortsWithoutUndoingRollbackOrRewritingNewerIdentity() {
        val state = LabWorkspaceState(initial)
        val run = LabBenchmarkRun(state) {}
        state.host.value = state.host.value.switch()
        run.advance(1L)
        assertEquals(LabBenchmarkStatus.INTERRUPTED, run.report?.status)
        assertFalse(state.host.value.mir)
        assertEquals(1, state.host.value.revision)
        assertEquals(true, state.host.value.rollback)
    }

    @Test
    fun cameraPublishedByTheReplayIsAcceptedButManualMotionInterruptsSampling() {
        val state = LabWorkspaceState(initial)
        val run = LabBenchmarkRun(state) { elapsed ->
            if (elapsed != null) {
                state.host.value = state.host.value.copy(viewport = MapViewport(scale = 1.0 + elapsed / 10_000.0))
            }
        }
        run.advance(0)
        run.advance(1_000_000_000)
        run.advance(1_100_000_000)
        run.advance(1_200_000_000)
        assertNull(run.report)
        state.host.value = state.host.value.copy(viewport = MapViewport(scale = 5.0))
        run.advance(1_300_000_000)
        assertEquals(LabBenchmarkStatus.INTERRUPTED, run.report?.status)
        assertEquals(initial, state.host.value.viewport)
    }
}
