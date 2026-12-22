/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.core.mapengine.render.comparisonPane

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.tiles.DeviceLoad
import bes.max.bmaps.core.mapengine.tiles.FeedbackBudget
import bes.max.bmaps.core.mapengine.tiles.MotionWindows
import bes.max.bmaps.core.mapengine.tiles.PreparationPool
import bes.max.bmaps.core.mapengine.tiles.TileConstraint
import bes.max.bmaps.core.mapengine.tiles.TileTrial
import bes.max.bmaps.core.mapengine.tiles.trialCeiling
import bes.max.bmaps.core.mapengine.vector.VectorInspectionState
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import bes.max.bmaps.core.mapengine.vector.MapVectorStats
import bes.max.bmaps.core.mapengine.vector.inspectionImages
import bes.max.bmaps.core.mapengine.vector.trimInspections
import bes.max.bmaps.core.mapengine.vector.vectorTransform


import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VectorLabStateTest {
    @Test fun uploadPressureNeedsAQuietIntervalAndReportsItsReason() {
        val budget = FeedbackBudget { DeviceLoad() }
        fun limit(ms: Long, pending: Boolean) = budget.limit(ms, 8, 1024, 4096, pending)
        assertEquals(1, limit(0, true))
        assertEquals(1, limit(16, false))
        assertEquals(1, limit(32, true))
        assertEquals(1, limit(270, false))
        assertEquals(TileConstraint.Upload, budget.reason)
        assertEquals(4, limit(282, false))
        assertEquals(TileConstraint.Output, budget.reason)
    }

    @Test fun adaptivePanesShareOnePoolAndReleaseIndependently() = kotlinx.coroutines.test.runTest {
        val pool = PreparationPool()
        val a = Any()
        val b = Any()
        assertTrue(pool.select(a, TileTrial.Adaptive, 2))
        assertTrue(pool.select(b, TileTrial.Adaptive, 4))
        assertTrue(pool.owns(a) && pool.owns(b))
        assertEquals(2, pool.limit)
        assertTrue(pool.select(a, TileTrial.Adaptive, 2, idle = true))
        assertEquals(4, pool.limit)
        assertTrue(pool.select(a, TileTrial.Adaptive, 1))
        assertEquals(1, pool.limit)
        assertEquals(1, pool.effective.value)
        assertEquals(false, pool.select(b, TileTrial.Feedback))
        pool.select(a, TileTrial.Standard)
        assertTrue(pool.owns(b))
        assertEquals(4, pool.effective.value)
        assertTrue(pool.select(b, TileTrial.Feedback))
        pool.select(b, TileTrial.Standard)
        assertEquals(false, pool.active)
    }

    @Test fun feedbackBudgetBoundsWorkBeforeAdmissionAndPollsOnlyUnderDemand() {
        var signals = DeviceLoad()
        var probes = 0
        val budget = FeedbackBudget { probes++; signals }
        fun limit(ms: Long, bytes: Long = 1024L * 1024, waiting: Boolean = false) =
            budget.limit(ms, 8, bytes, 6L * 1024 * 1024, waiting)
        assertEquals(0, probes)
        assertEquals(6, limit(0))
        assertEquals(4, limit(100, 1280L * 1024))
        assertEquals(1, limit(101, waiting = true))
        assertEquals(1, probes)
        signals = DeviceLoad(powerSave = true)
        assertEquals(2, limit(500))
        signals = DeviceLoad(hot = true)
        assertEquals(1, limit(1000))
        signals = DeviceLoad(lowMemory = true)
        assertEquals(1, limit(1500))
        signals = DeviceLoad()
        assertEquals(6, limit(2000))
        assertEquals(1, budget.limit(2001, 1, 256, 4096, false))
    }

    @Test fun movingWindowsRejectMissingPacingAndResetOnReversalAndIdle() {
        val meter = MotionWindows()
        fun sample(ms: Long, useful: Int, frames: Int, gaps: Int = 0, mode: Int = 1) =
            meter.sample(ms, mode, useful, frames, gaps, true)
        assertEquals(null, sample(0, 0, 0))
        assertEquals(false, sample(250, 4, 0)?.benefit)
        assertEquals(false, sample(500, 7, 10)?.benefit)
        assertEquals(true, sample(750, 12, 20)?.benefit)
        assertEquals(true, sample(1000, 18, 30, 3)?.pressure)
        assertEquals(null, sample(1250, 25, 40, 3, -1))
        assertEquals(false, sample(1500, 31, 50, 3, -1)?.benefit)
        meter.reset()
        assertEquals(null, sample(2000, 38, 65, 3))
    }

    @Test fun adaptiveStartupReservesCapacityForInteractionAndReportsTheCurrentLimit() {
        assertEquals(listOf(1, 1, 1, 2, 3, 4, 4), listOf(0, 1, 2, 3, 4, 8, 12).map(::trialCeiling))
        val viewer = MapRenderer()
        assertEquals(TileTrial.Adaptive, viewer.tileTrial.value)
        assertEquals(false, viewer.inspection.active.value)
        assertEquals(false, viewer.adaptiveInertia.value)
        viewer.setVectorInspection(true)
        viewer.setTileTrial(TileTrial.Standard)
        assertEquals(TileTrial.Standard, viewer.tileTrial.value)
        viewer.setTileTrial(TileTrial.Adaptive)
        assertEquals(TileTrial.Adaptive, viewer.tileTrial.value)
        assertEquals(2, viewer.appliedPainters.value)
        viewer.setVectorInspection(false)
        assertEquals(TileTrial.Adaptive, viewer.tileTrial.value)
    }

    @Test fun fixedWorkersRequireInspectionAndResetOnExit() {
        val viewer = MapRenderer()
        viewer.setTileTrial(TileTrial.Cpu8Outer8)
        assertEquals(TileTrial.Adaptive, viewer.tileTrial.value)
        viewer.setVectorInspection(true)
        viewer.setTileTrial(TileTrial.Cpu8Outer4)
        assertEquals(4, viewer.tileTrial.value.effective)
        assertEquals(TileTrial.Adaptive, MapRenderer().tileTrial.value)
        viewer.setVectorInspection(false)
        assertEquals(TileTrial.Adaptive, viewer.tileTrial.value)
    }

    @Test fun trialCapacityCannotBeClaimedOrReleasedByAnotherPane() = kotlinx.coroutines.test.runTest {
        val pool = PreparationPool()
        val a = Any()
        val b = Any()
        assertTrue(pool.select(a, TileTrial.Cpu8Outer8))
        assertEquals(false, pool.select(b, TileTrial.Cpu4Outer8))
        pool.select(b, TileTrial.Standard)
        assertTrue(pool.owns(a))
        pool.select(a, TileTrial.Standard)
        assertEquals(false, pool.owns(a))
        assertTrue(pool.select(b, TileTrial.Cpu2Outer8))
    }

    @Test fun adaptiveInertiaOnlyAppliesDuringInspectionOnTheSelectedRenderer() {
        val lab = MapRenderer()
        lab.setAdaptiveInertia(true)
        assertEquals(false, lab.adaptiveInertia.value)
        lab.setVectorInspection(true)
        lab.setAdaptiveInertia(true)
        assertTrue(lab.adaptiveInertia.value)
        assertEquals(false, MapRenderer().adaptiveInertia.value)
        lab.setVectorInspection(false)
        assertEquals(false, lab.adaptiveInertia.value)
    }

    @Test fun inspectionBudgetKeepsRecentMetadataWithoutEvictingTilePixels() {
        val retained = mutableListOf(8, 5, 6, 4)
        trimInspections(retained.indices, 10L, { retained[it] }) { retained[it] = 0 }
        assertEquals(listOf(0, 0, 6, 4), retained)
    }

    @Test fun previewAndHighlightedTexturesKeepTheSameInspectedOwner() {
        val preview = MirPixels(1,1,ByteArray(4))
        val full = MirPixels(2,2,ByteArray(16),preview,quadrantAtlas = false)
        val highlight = MirPixels(2,2,ByteArray(16))
        val images = inspectionImages(full, highlight)
        assertEquals(setOf(full, preview, highlight), images)
        assertTrue(MirPixels(1,1,ByteArray(4)) !in images)
    }

    @Test fun quickModeChangesKeepSettledMetricsAndDiscardDetachedFrames() {
        val lab = VectorInspectionState()
        lab.inspection(true)
        val frame = MirGraphicsFrame(32,32,emptyList())
        lab.submitted(frame, 10, longArrayOf(0,0,0,0), null)
        lab.path.value = MapVectorPath.Split
        lab.confirm(frame, frame)
        lab.submitted(frame, 15, longArrayOf(0,0,128,64), null)
        assertEquals(128L, lab.stats.value.residentBytes)
        lab.submitted(frame, 20, longArrayOf(0,0,256,128), null)
        assertEquals(256L, lab.stats.value.residentBytes)
        lab.detach(frame.copy())
        assertEquals(256L, lab.stats.value.residentBytes)
        lab.detach(frame)
        assertEquals(MapVectorStats(), lab.stats.value)
    }

    @Test fun pairedComparisonKeepsIndexedGeometryUntilBothPanesClose() {
        val renderer = MapRenderer()
        if (!renderer.supportsPairedMaps) return
        renderer.compareMaps(true)
        renderer.setTileTrial(TileTrial.Adaptive)
        assertEquals(TileTrial.Standard, renderer.tileTrial.value)
        for (path in listOf(MapVectorPath.Cpu, MapVectorPath.Split)) {
            renderer.setVectorPath(path)
            assertEquals(MapVectorPath.Indexed, renderer.vectorPath.value)
        }
        renderer.compareMaps(false)
        assertEquals(TileTrial.Adaptive, renderer.tileTrial.value)
        assertEquals(MapVectorPath.Cpu, renderer.vectorPath.value)
        renderer.setVectorInspection(true)
        renderer.setVectorPath(MapVectorPath.Split)
        assertEquals(MapVectorPath.Split, renderer.vectorPath.value)
    }

    @Test fun closingThePreviousInspectorKeepsComparisonActive() {
        val renderer = MapRenderer()
        if (!renderer.supportsPairedMaps) return
        renderer.setVectorInspection(true)
        renderer.compareMaps(true)
        renderer.setVectorInspection(false)
        assertTrue(renderer.inspection.active.value)
        assertEquals(MapVectorPath.Indexed, renderer.vectorPath.value)
        renderer.compareMaps(false)
        assertEquals(false, renderer.inspection.active.value)
        assertEquals(MapVectorPath.Cpu, renderer.vectorPath.value)
    }

    @Test fun identicalPanesSplitTheLongerAxisAndLeaveOddPixelsInTheDivider() {
        fun pane(w: Int, h: Int) = comparisonPane(androidx.compose.ui.unit.IntSize(w,h))
        assertEquals(androidx.compose.ui.unit.IntSize(1920,1500), pane(1920,3000))
        assertEquals(androidx.compose.ui.unit.IntSize(1500,1920), pane(3001,1920))
        assertEquals(androidx.compose.ui.unit.IntSize(401,200), pane(401,401))
    }

    @Test fun comparisonDefaultsToCpuAndDoesNotLeakAcrossViewers() {
        val viewer = MapRenderer()
        val lab = MapRenderer()
        assertEquals(MapVectorPath.Cpu, lab.vectorPath.value)
        lab.setVectorInspection(true)
        lab.setVectorPath(MapVectorPath.Split)
        lab.setVectorCategoryVisible("food", false)
        assertTrue("food" in lab.hiddenVectorCategories.value)
        assertEquals(MapVectorPath.Cpu, viewer.vectorPath.value)
        assertTrue(viewer.hiddenVectorCategories.value.isEmpty())
        lab.setVectorInspection(false)
        assertEquals(MapVectorPath.Cpu, lab.vectorPath.value)
        assertEquals(null, lab.selectedVectorFeature.value)
    }

    @Test fun archivedChildPlacementReconstructsTheRotatedParentAndKeepsTheVisibleClip() {
        val draw = MirGraphicsQuad(
            MirPixels(1,1,byteArrayOf(0,0,0,-1)),
            floatArrayOf(100f,20f,100f,60f,20f,60f,20f,20f), 1f,
            floatArrayOf(.5f,0f,1f,0f,1f,1f,.5f,1f),
        )
        val transform = requireNotNull(draw.vectorTransform(VectorDetail(2,1,0)))
        assertEquals(MapWindow(.75,0.0,1.0,.5), transform.clip)
        assertEquals(100.0, transform.x)
        assertEquals(-100.0, transform.y)
        assertEquals(60.0, transform.rightY)
        assertEquals(-60.0, transform.bottomX)
    }

    @Test fun collapsedUvNeverProducesAPick() {
        val draw = MirGraphicsQuad(MirPixels(1,1,ByteArray(4)), FloatArray(8), 1f, FloatArray(8))
        assertEquals(null, draw.vectorTransform(VectorDetail()))
    }
}
