/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.integration.MirTileTransition

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.render.MirZoomBlend
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.tiles.MirTileFrame
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MirFlashTest {
    private val config = MapConfig(TilePyramid(ZoomRange(0, 4)))
    private val blend = MirZoomBlend()
    private val transition = MirTileTransition()

    private fun camera(scale: Double) = mirCamera(1, 1, config, IntSize(256, 256), MapViewport(scale = scale))

    private fun tile(left: Float = 0f, right: Float = 256f) = MirGraphicsQuad(
        MirPixels(1, 1, ByteArray(4) { -1 }),
        floatArrayOf(left, 0f, right, 0f, right, 256f, left, 256f), 1f,
    )

    private fun show(camera: MapCameraSnapshot, pending: Boolean, vararg tiles: MirGraphicsQuad) {
        val frame = MirGraphicsFrame(256, 256, tiles.toList(), rasterEnd = tiles.size)
        blend.update(transition.grid(MirTileFrame(camera, frame, pending), camera), camera)
    }

    private fun assertCovered(camera: MapCameraSnapshot) {
        val frame = MirSlotCache().stage(requireNotNull(blend.project(camera)))
        for (x in 4..252 step 8) {
            val covered = frame.draws.any { it.xy[0] <= x && it.xy[2] >= x && it.opacity == 1f }
            assertTrue(covered, "Background visible at x=$x")
        }
    }

    @Test fun firstPartialZoomOutKeepsBothWideCoverageAndSharpCenter() {
        val wide = camera(1.0)
        val detail = tile()
        show(wide, false, tile())
        show(camera(4.0), false, detail)
        blend.advance(120_000_000)
        assertCovered(wide)
        show(wide, true, tile(0f, 128f))
        assertCovered(wide)
        assertTrue(blend.project(wide)!!.backdrop.any { it.image === detail.image })
        show(wide, false)
        assertTrue(blend.project(wide)!!.backdrop.isEmpty())
    }

    @Test fun repeatedPlanDuringFadeDoesNotExposeBackground() {
        val zoom = camera(2.0)
        val left = tile(0f, 128f)
        val right = tile(128f, 256f)
        show(camera(1.0), false, tile())
        show(zoom, true, left)
        show(zoom, false, left, right)
        blend.advance(30_000_000)
        assertCovered(zoom)
        show(zoom, false, left, right)
        assertCovered(zoom)
        blend.advance(120_000_000)
        assertEquals(0, blend.project(zoom)!!.backdrop.size)
    }

    @Test fun continuousZoomKeepsTheOriginalOverviewForTheReturnTrip() {
        val pyramid = MapConfig(TilePyramid(ZoomRange(0, 16)))
        fun at(scale: Double) = mirCamera(1, 1, pyramid, IntSize(256, 256), MapViewport(scale = scale))
        for (power in 0..6) {
            show(at((1 shl power).toDouble()), false, tile())
            blend.advance(120_000_000)
        }
        assertCovered(at(1.0))
        show(at(1.0), true)
        assertCovered(at(1.0))
    }

    @Test fun finalZoomOutTileKeepsWideCoverageUntilOpaque() {
        val wide = camera(1.0)
        show(wide, false, tile())
        show(camera(4.0), false, tile())
        blend.advance(120_000_000)
        val left = tile(0f, 128f)
        show(wide, true, left)
        show(wide, false, left, tile(128f, 256f))
        blend.advance(60_000_000)
        assertCovered(wide)
        blend.advance(60_000_000)
        assertTrue(blend.project(wide)!!.backdrop.isEmpty())
    }

    @Test fun wideMapSurvivesWhenAllThreeGridsExceedTheSlotBudget() {
        val wide = camera(1.0)
        fun grid(count: Int) = Array(count) { tile(256f * it / count, 256f * (it + 1) / count) }
        show(wide, false, *grid(24))
        show(camera(4.0), false, *grid(24))
        blend.advance(120_000_000)
        show(wide, true, *grid(20))
        assertCovered(wide)
    }

    @Test fun fastPanUsesOverviewBeyondThePreviousViewport() {
        val detail = camera(4.0)
        val moved = mirCamera(1, 1, config, IntSize(256, 256), MapViewport(MapPoint(.7, .5), 4.0))
        show(camera(1.0), false, tile())
        show(detail, false, tile())
        blend.advance(120_000_000)
        assertCovered(moved)
        show(moved, true, tile(0f, 64f))
        assertCovered(moved)
    }

    @Test fun arrivingTilesDoNotReplaceTheirOwnBackdropDuringTheFade() {
        val wide = camera(1.0)
        val first = tile()
        show(wide, false, first)
        show(camera(4.0), false, tile())
        blend.advance(120_000_000)
        val left = tile(0f, 128f)
        show(wide, true, left)
        show(wide, false, left, tile(128f, 256f))
        val frame = requireNotNull(blend.project(wide))
        assertTrue(frame.backdrop.any { it.image === first.image })
        assertTrue(frame.backdrop.none { it.image === left.image })
    }

    @Test fun repeatedZoomOutFrameRetainsTheOriginalBackdrop() {
        val wide = camera(1.0)
        val left = tile(0f, 128f)
        val right = tile(128f, 256f)
        show(wide, false, tile())
        show(camera(4.0), false, tile())
        blend.advance(120_000_000)
        show(wide, true, left)
        repeat(2) {
            show(wide, false, left, right)
            blend.advance(30_000_000)
            assertCovered(wide)
        }
    }

    @Test fun worldOverviewIsNotProjectedAtExtremeMagnification() {
        val pyramid = MapConfig(TilePyramid(ZoomRange(0, 16)))
        fun at(scale: Double) = mirCamera(1, 1, pyramid, IntSize(256, 256), MapViewport(scale = scale))
        val world = tile()
        show(at(1.0), false, world)
        for (power in 1..7) {
            show(at((1 shl power).toDouble()), false, tile())
            blend.advance(120_000_000)
        }
        assertTrue(blend.project(at(64.0))!!.backdrop.none { it.image === world.image })
        assertCovered(at(1.0))
    }

    @Test fun deepZoomRetainsALocalOverviewAndTheReturnToFit() {
        val pyramid = MapConfig(TilePyramid(ZoomRange(0, 16)))
        fun at(scale: Double) = mirCamera(1, 1, pyramid, IntSize(256, 256), MapViewport(scale = scale))
        for (power in 0..11) {
            show(at((1 shl power).toDouble()), false, tile())
            blend.advance(120_000_000)
        }
        assertCovered(at(1024.0))
        assertCovered(at(1.0))
    }

    @Test fun mobileStagingKeepsWideCoverageWithOverlayPressure() {
        val wide = camera(1.0)
        fun grid(count: Int) = Array(count) { tile(256f * it / count, 256f * (it + 1) / count) }
        show(wide, false, *grid(24))
        show(camera(4.0), false, *grid(24))
        blend.advance(120_000_000)
        show(wide, true, *grid(20))
        val frame = requireNotNull(blend.project(wide))
        val overlays = List(16) { tile() }
        val cache = MirSlotCache()
        val staged = cache.stageTiles(frame.copy(draws = frame.draws + overlays))
        assertEquals(64, staged.draws.size)
        assertEquals(overlays, staged.draws.takeLast(16))
        assertTrue(cache.render(staged, { _, _ -> true }, { true }))
        for (x in 4..252 step 8) {
            assertTrue(staged.draws.take(staged.rasterStart).any { it.xy[0] <= x && it.xy[2] >= x })
        }
    }

    @Test fun deepPanDoesNotDiscardTheFitOverviewWhenAllTilesArriveTogether() {
        val pyramid = MapConfig(TilePyramid(ZoomRange(0, 16)))
        fun at(scale: Double, x: Double = .5) =
            mirCamera(1, 1, pyramid, IntSize(256, 256), MapViewport(MapPoint(x, .5), scale))
        for (power in 0..6) {
            show(at((1 shl power).toDouble()), false, tile())
            blend.advance(120_000_000)
        }
        val pan = at(64.0, .505)
        show(pan, true)
        show(pan, false, tile())
        blend.advance(120_000_000)
        assertCovered(at(1.0))
    }

    @Test fun repeatedTexturesDoNotConsumeMultipleSlots() {
        val wide = camera(1.0)
        val repeated = tile()
        val detail = tile()
        show(wide, false, *Array(24) { repeated })
        show(camera(4.0), false, *Array(24) { detail })
        blend.advance(120_000_000)
        show(wide, true, *Array(20) { tile() })
        assertEquals(24, blend.project(wide)!!.backdrop.count { it.image === detail.image })
    }

    @Test fun firstGridSurvivesZoomBeforeTheStartupFadeFinishes() {
        val wide = camera(1.0)
        show(wide, true)
        show(wide, false, tile())
        blend.advance(30_000_000)
        show(camera(4.0), false, tile())
        blend.advance(120_000_000)
        assertCovered(wide)
    }

    @Test fun reloadedSameGridDoesNotFadeThroughToTheTheme() {
        val wide = camera(1.0)
        show(wide, false, tile())
        show(wide, true)
        show(wide, false, tile())
        assertCovered(wide)
    }
}
