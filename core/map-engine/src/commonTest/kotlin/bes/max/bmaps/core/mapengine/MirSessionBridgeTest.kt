/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.CameraMoveOutcome
import bes.max.bmaps.core.mapengine.camera.CameraMoveResult
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.core.mapengine.integration.MapRendererEvent
import bes.max.bmaps.core.mapengine.integration.MapRendererState
import bes.max.bmaps.core.mapengine.integration.MirTileTransition

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.cameraDestination
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.render.MirZoomBlend
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.camera.point
import bes.max.bmaps.core.mapengine.render.withBackground
import bes.max.bmaps.core.mapengine.render.withGeometry
import bes.max.bmaps.core.mapengine.tiles.MirTileFrame
import bes.max.bmaps.core.mapengine.tiles.TileTrial
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import bes.max.bmaps.core.mapengine.vector.VectorOptions
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class MirSessionBridgeTest {
    private val zoomConfig = MapConfig(TilePyramid(ZoomRange(0, 1)))
    private fun quad(left: Float, top: Float, right: Float, bottom: Float, opacity: Float) = MirGraphicsQuad(
        MirPixels(1, 1, byteArrayOf(32, 16, 8, -1)),
        floatArrayOf(left, top, right, top, right, bottom, left, bottom), opacity,
    )

    @Test fun reversingPartialZoomRestoresSharpPixelsWithoutASecondFade() {
        val initial = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val old = quad(0f, 0f, 256f, 256f, 1f)
        val detail = quad(-128f, -128f, 128f, 128f, 1f)
        val blend = MirZoomBlend()
        val base = MirTileFrame(initial, MirGraphicsFrame(256, 256, listOf(old)), false)
        blend.update(base)
        blend.update(MirTileFrame(zoomed, base.frame.copy(draws = listOf(detail)), true))
        blend.advance(30_000_000)
        assertSame(old.image, blend.project(zoomed)!!.backdrop.single().image)
        blend.update(base)
        assertSame(base.frame, blend.project(initial))
        assertFalse(blend.animating)
    }

    @Test fun panKeepsMissingOpaqueNeighborsAndNeverRefadesReturningCoverage() {
        val first = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val moved = first.copy(viewport = first.viewport.copy(center = MapPoint(.55, .5)),
            visibleWindow = first.visibleWindow.copy(left = .3, right = .8))
        val old = quad(0f, 0f, 128f, 256f, 1f)
        val ready = quad(128f, 0f, 256f, 256f, 1f)
        val blend = MirZoomBlend()
        fun show(camera: MapCameraSnapshot, pending: Boolean, vararg tiles: MirGraphicsQuad) =
            blend.update(MirTileFrame(camera, MirGraphicsFrame(256, 256, tiles.toList()), pending))
        show(first, false, old, ready)
        show(moved, true, ready)
        val partial = assertNotNull(blend.project(moved))
        assertTrue(partial.backdrop.any { it.image === old.image })
        assertEquals(1f, partial.draws.single().opacity)
        show(first, false, old, ready)
        val returned = assertNotNull(blend.project(first))
        assertTrue(returned.backdrop.isEmpty())
        assertTrue(returned.draws.all { it.opacity == 1f })
        assertFalse(blend.animating)
    }

    @Test fun opaqueZoomRevealsReadyDetailWithoutUncoveringMissingNeighbors() {
        val initial = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val old = quad(0f, 0f, 256f, 256f, 1f)
        val left = quad(-128f, -128f, 128f, 128f, 1f)
        val right = quad(128f, -128f, 384f, 128f, 1f)
        val transition = MirTileTransition()
        val blend = MirZoomBlend()
        fun show(camera: MapCameraSnapshot, pending: Boolean, vararg tiles: MirGraphicsQuad) {
            val update = MirTileFrame(camera, MirGraphicsFrame(256, 256, tiles.toList()), pending)
            blend.update(transition.grid(update, camera), camera)
        }
        show(initial, false, old)
        show(zoomed, true, left)
        blend.advance(60_000_000)
        val partial = assertNotNull(blend.project(zoomed))
        assertSame(old.image, partial.backdrop.single().image)
        assertTrue(partial.outgoing.isEmpty())
        assertSame(left.image, partial.draws.single().image)
        assertTrue(partial.draws.single().opacity in .4f.. .8f)
        show(zoomed, false, left, right)
        blend.advance(60_000_000)
        val ready = assertNotNull(blend.project(zoomed))
        assertEquals(1f, ready.draws.first().opacity)
        assertTrue(ready.draws.last().opacity < 1f)
        blend.advance(60_000_000)
        assertTrue(blend.project(zoomed)!!.backdrop.isEmpty())
        assertFalse(blend.animating)
    }

    @Test fun arrivingTilesFadeIndependentlyAndReuseTheirUploads() {
        val camera = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val left = quad(0f, 0f, 128f, 256f, 1f)
        val right = quad(128f, 0f, 256f, 256f, 1f)
        val blend = MirZoomBlend()
        fun show(vararg tiles: MirGraphicsQuad, pending: Boolean = true) {
            blend.update(MirTileFrame(camera, MirGraphicsFrame(256, 256, tiles.toList()), pending))
        }
        val cache = MirSlotCache()
        var uploads = 0
        fun frame(): List<MirGraphicsQuad> {
            val current = assertNotNull(blend.project(camera))
            assertTrue(cache.render(current, { _, _ -> uploads++; true }, { true }))
            return current.draws
        }
        show()
        show(left)
        assertTrue(blend.animating)
        val start = frame().single().opacity
        assertTrue(start > 0f && start < .5f)
        blend.advance(60_000_000)
        val middle = frame().single().opacity
        assertTrue(middle > start && middle < 1f)
        show(left, right, pending = false)
        assertEquals(listOf(middle, start), frame().map { it.opacity })
        blend.advance(60_000_000)
        assertEquals(listOf(1f, middle), frame().map { it.opacity })
        blend.advance(60_000_000)
        assertFalse(blend.animating)
        assertEquals(listOf(left, right), frame())
        assertEquals(2, uploads)
    }

    @Test fun pendingTilesPreserveLayerOpacityAndCancelDepartedFades() {
        val camera = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val blend = MirZoomBlend()
        val frame = MirGraphicsFrame(256, 256, emptyList())
        val tile = quad(0f, 0f, 256f, 256f, 1f)
        blend.update(MirTileFrame(camera, frame, true))
        blend.update(MirTileFrame(camera, frame.copy(draws = listOf(tile)), true))
        assertTrue(blend.animating)
        blend.update(MirTileFrame(camera, frame, true))
        assertFalse(blend.animating)
        val transparent = frame.copy(draws = listOf(tile.copy(opacity = .6f)))
        blend.update(MirTileFrame(camera, transparent, false))
        assertFalse(blend.animating)
        assertSame(transparent, blend.project(camera))
    }

    @Test fun lastArrivingTileKeepsItsBackdropUntilOpaque() {
        val wide = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoom = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val overview = quad(0f, 0f, 256f, 256f, 1f)
        val left = quad(0f, 0f, 128f, 256f, 1f)
        val right = quad(128f, 0f, 256f, 256f, 1f)
        val blend = MirZoomBlend()
        blend.update(MirTileFrame(wide, MirGraphicsFrame(256, 256, listOf(overview)), false))
        val detail = MirGraphicsFrame(256, 256, listOf(left))
        blend.update(MirTileFrame(zoom, detail, false))
        blend.advance(120_000_000)
        blend.update(MirTileFrame(zoom, detail, true))
        blend.update(MirTileFrame(zoom, detail.copy(draws = listOf(left, right)), false))
        assertSame(overview.image, blend.project(zoom)!!.backdrop.single().image)
        blend.advance(120_000_000)
        assertTrue(blend.project(zoom)!!.backdrop.isEmpty())
    }

    @Test fun promotionInheritsThePreviewFade() {
        val camera = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val preview = quad(0f, 0f, 256f, 256f, 1f)
        val full = preview.copy(image = MirPixels(2, 2, ByteArray(16) { -1 }, preview.image))
        val blend = MirZoomBlend()
        val frame = MirGraphicsFrame(256, 256, emptyList())
        blend.update(MirTileFrame(camera, frame, true))
        blend.update(MirTileFrame(camera, frame.copy(draws = listOf(preview)), true))
        blend.advance(60_000_000)
        val middle = blend.project(camera)!!.draws.single().opacity
        blend.update(MirTileFrame(camera, frame.copy(draws = listOf(full)), false))
        assertEquals(middle, blend.project(camera)!!.draws.single().opacity)
        blend.advance(60_000_000)
        assertFalse(blend.animating)
    }

    @Test fun reprojectedInspectionRetainsItsPathAndDoesNotFade() {
        val camera = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val options = VectorOptions(inspection = true, path = MapVectorPath.Indexed, economy = true)
        val target = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val transition = MirTileTransition()
        val frame = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val grid = transition.grid(MirTileFrame(camera, frame, true, options = options), target)
        assertEquals(options, grid.options)
        assertEquals(camera.copy(viewport = target.viewport, visibleWindow = target.visibleWindow), grid.camera)
        val blend = MirZoomBlend()
        blend.update(grid.copy(frame = frame.copy(draws = emptyList())))
        blend.update(grid)
        assertFalse(blend.animating)
    }

    @Test fun differentSourcesProjectedOntoOneCameraDoNotStartAnArrival() {
        val camera = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val frame = MirGraphicsFrame(256, 256, emptyList())
        val blend = MirZoomBlend()
        blend.update(MirTileFrame(camera, frame, true), zoomed)
        val full = frame.copy(draws = listOf(quad(0f, 0f, 256f, 256f, 1f)))
        blend.update(MirTileFrame(camera, full, false), camera)
        assertFalse(blend.animating)
    }

    @Test fun paletteChangesFadeEvenWhenTheGridIsUnchanged() {
        val camera = mirCamera(1,1,zoomConfig,layout,MapViewport())
        val dark = VectorOptions(night = true)
        val day = MirGraphicsFrame(256,256,listOf(quad(0f,0f,256f,256f,1f)))
        val night = day.copy(draws = listOf(quad(0f,0f,256f,256f,1f)))
        val blend = MirZoomBlend()
        blend.update(MirTileFrame(camera,day,false))
        blend.update(MirTileFrame(camera,night,false, options = dark))
        assertTrue(blend.animating)
        blend.advance(60_000_000)
        val middle = assertNotNull(blend.project(camera))
        assertEquals(day.draws.single().image, middle.outgoing.single().image)
        assertEquals(.5f, middle.outgoing.single().opacity)
        assertEquals(night.draws.single().image, middle.draws.single().image)
        blend.advance(60_000_000)
        assertTrue(assertNotNull(blend.project(camera)).outgoing.isEmpty())
    }

    @Test fun savedBoundsClipCurrentFadingAndPendingGridsWithoutStretching() {
        val config = zoomConfig.copy(pyramid = zoomConfig.pyramid.copy(contentBounds = MapWindow(.375,.375,.625,.625)))
        // Exercise a parent grid outside the normal fit limit, as during a transition.
        fun snapshot(view: MapViewport) = mirCamera(1,1,zoomConfig,layout,view).copy(pyramid = config.pyramid)
        val wide = snapshot(MapViewport())
        val detail = snapshot(MapViewport(scale = 2.0))
        val full = MirGraphicsFrame(256,256,listOf(quad(0f,0f,256f,256f,1f)))
        val fresh = full.copy(draws = listOf(quad(0f,0f,256f,256f,1f)))
        val blend = MirZoomBlend()
        blend.update(MirTileFrame(wide,full,false))
        blend.update(MirTileFrame(detail,fresh,false))
        val fading = assertNotNull(blend.project(detail))
        val expected = floatArrayOf(64f,64f,192f,64f,192f,192f,64f,192f)
        assertContentEquals(expected, fading.draws.single().xy)
        assertContentEquals(expected, fading.outgoing.single().xy)
        assertContentEquals(floatArrayOf(.375f,.375f,.625f,.375f,.625f,.625f,.375f,.625f), fading.outgoing.single().uv)
        blend.advance(120_000_000)
        val pan = snapshot(MapViewport(MapPoint(.625,.5),2.0))
        blend.update(MirTileFrame(pan,fresh,true))
        val moving = assertNotNull(blend.project(pan))
        assertEquals(128f, moving.backdrop.single().xy[2])
        assertEquals(128f, moving.draws.single().xy[2])
    }

    @Test fun zoomReprojectsResidentPixelsAcrossDelayedReplacementAndFadesOnlyTheOutgoingRaster() {
        val initial = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val old = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val fresh = old.copy(draws = listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val transition = MirZoomBlend()
        val cache = MirSlotCache()
        transition.update(MirTileFrame(initial, old, false))
        assertTrue(cache.render(old, { _, _ -> true }, { true }))
        val projected = assertNotNull(transition.project(zoomed))
        assertEquals(-128f, projected.draws.single().xy[0])
        transition.update(MirTileFrame(zoomed, fresh.copy(draws = emptyList()), true))
        assertSame(old.draws.single().image, cache.stage(transition.project(zoomed)!!).draws.single().image)
        transition.update(MirTileFrame(zoomed, fresh, false))
        assertTrue(transition.animating)
        transition.advance(60_000_000L)
        val pin = quad(10f, 10f, 20f, 20f, 1f)
        val base = transition.project(zoomed)!!.withBackground(Color.Black)
        val scene = base.copy(draws = base.draws + pin)
        val staged = cache.stage(scene)
        assertEquals(listOf(1f, 1f, .5f, 1f), staged.draws.map { it.opacity })
        assertSame(old.draws.single().image, staged.draws[2].image)
        assertSame(pin, staged.draws.last())
        assertFalse(cache.canAdvance(scene, staged))
        cache.reset()
        assertEquals(scene.draws, cache.stage(scene).draws)
        transition.advance(60_000_000L)
        assertFalse(transition.animating)
        assertSame(fresh, transition.project(zoomed))
    }

    @Test fun localOverviewReplacesWorldViewAfterInitialLocationJump() {
        val config = MapConfig(TilePyramid(ZoomRange(0, 20)))
        fun at(scale: Double) = mirCamera(1, 1, config, layout, MapViewport(scale = scale))
        fun frame() = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val blend = MirZoomBlend()
        val local = frame()
        blend.update(MirTileFrame(at(1.0), frame(), false))
        blend.update(MirTileFrame(at(1024.0), local, false))
        blend.advance(120_000_000)
        blend.update(MirTileFrame(at(16384.0), frame(), false))
        blend.advance(120_000_000)
        val scene = blend.project(at(4096.0))!!
        assertSame(local.draws.single().image, scene.backdrop.single().image)
    }

    @Test fun pinchingBackOutRevealsTheWideMapBeforeAnyTileReadCompletes() {
        val wide = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val full = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val detail = full.copy(draws = listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val blend = MirZoomBlend()
        blend.update(MirTileFrame(wide, full, false))
        blend.update(MirTileFrame(zoomed, detail, false))
        blend.advance(120_000_000)
        val cache = MirSlotCache()
        val scene = blend.project(wide)!!.withBackground(Color.Black)
        val shown = cache.stage(scene)
        assertEquals(3, shown.draws.size)
        assertSame(full.draws.single().image, shown.draws[1].image)
        assertContentEquals(full.draws.single().xy, shown.draws[1].xy)
        assertEquals(64f, shown.draws[2].xy[0])
        assertFalse(cache.canAdvance(scene, shown))
        blend.update(MirTileFrame(wide, full.copy(draws = emptyList()), false))
        assertTrue(cache.stage(blend.project(wide)!!).draws.isEmpty())
    }

    @Test fun reversingAfterAQuarterFadePreservesTheDisplayedMix() {
        val camera = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val old = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val fresh = old.copy(draws = listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val blend = MirZoomBlend()
        blend.update(MirTileFrame(camera, old, false))
        blend.update(MirTileFrame(zoomed, fresh, false))
        blend.advance(30_000_000)
        val before = blend.project(zoomed)!!.outgoing.single().opacity
        blend.update(MirTileFrame(camera, old, false))
        val after = blend.project(camera)!!.outgoing.single()
        assertSame(fresh.draws.single().image, after.image)
        assertEquals(1f - before, after.opacity, 0.00001f)
        blend.advance(30_000_000)
        assertFalse(blend.animating)
    }

    @Test fun reversingZoomWhileWaitingCancelsTheOutgoingPass() {
        val camera = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val old = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val blend = MirZoomBlend()
        blend.update(MirTileFrame(camera, old, false))
        blend.update(MirTileFrame(zoomed, old.copy(draws = emptyList()), true))
        blend.update(MirTileFrame(camera, old, false))
        assertFalse(blend.animating)
        assertSame(old, blend.project(camera))
    }

    @Test fun transparentPixelDoesNotAccumulateOverThePreviousZoom() {
        val initial = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val old = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val fresh = old.copy(draws = listOf(old.draws.single().copy(image = MirPixels(1, 1, byteArrayOf(0,0,0,0)))))
        val blend = MirZoomBlend()
        blend.update(MirTileFrame(initial, old, false))
        blend.update(MirTileFrame(zoomed, fresh, false))
        assertFalse(blend.animating)
        assertSame(fresh, blend.project(zoomed))
    }

    @Test fun themeChangeKeepsCompleteFrameWhileReplacementLoads() {
        val camera = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val dark = VectorOptions(night = true)
        val day = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val partial = day.copy(draws = listOf(quad(0f, 0f, 128f, 128f, 1f)))
        val transition = MirTileTransition()
        transition.frame(MirTileFrame(camera, day, false), camera)
        assertSame(day, transition.frame(MirTileFrame(camera, partial, true, options = dark), camera))
        assertSame(partial, transition.frame(MirTileFrame(camera, partial, false, options = dark), camera))
    }

    @Test fun paintedTrianglesCannotIncreasePendingTileCoverage() {
        val initial = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val old = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, 1f)))
        val base = quad(0f, 0f, 128f, 128f, 1f)
        val triangles = (1..5).map {
            val x = it.toFloat()
            base.copy(xy = floatArrayOf(x, 0f, 128f, 0f, x, 128f, x, 128f))
        }
        val transition = MirTileTransition()
        transition.frame(MirTileFrame(initial, old, false), initial)
        val partial = old.copy(draws = listOf(base) + triangles)
        val visible = transition.frame(MirTileFrame(zoomed, partial, true), zoomed)
        assertSame(old.draws.single().image, visible.draws.single().image)
        assertSame(partial, transition.frame(MirTileFrame(zoomed, partial, false), zoomed))
    }

    @Test fun zoomRetainsCompleteTranslucentCoverageUntilReplacementSettles() {
        val initial = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val old = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, .5f), quad(0f, 0f, 256f, 256f, .25f)))
        val partial = old.copy(draws = listOf(quad(-128f, -128f, 128f, 128f, .5f)))
        val transition = MirTileTransition()
        transition.frame(MirTileFrame(initial, old, false), initial)
        val pending = MirTileFrame(zoomed, partial, true)
        val visible = transition.frame(pending, zoomed)
        assertEquals(old.draws.map { it.image }, visible.draws.map { it.image })
        assertEquals(listOf(.5f, .25f), visible.draws.map { it.opacity })
        for (draw in visible.draws) {
            assertContentEquals(floatArrayOf(-128f, -128f, 384f, -128f, 384f, 384f, -128f, 384f), draw.xy)
        }
        // A settled plan may have missing tiles. Its holes and layer order are authoritative.
        assertSame(partial, transition.frame(pending.copy(pending = false), zoomed))
        val blank = old.copy(draws = emptyList())
        assertSame(blank, transition.frame(MirTileFrame(zoomed, blank, false), zoomed))
    }

    @Test fun continuingPanCannotKeepAnIncompleteZoomOnThePreviousLevelIndefinitely() {
        val clock = TestTimeSource()
        val transition = MirTileTransition(clock)
        val initial = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val old = MirGraphicsFrame(256, 256, listOf(quad(0f, 0f, 256f, 256f, .5f)))
        val partial = old.copy(draws = listOf(quad(-128f, -128f, 128f, 128f, .5f)))
        transition.frame(MirTileFrame(initial, old, false), initial)
        fun pan(x: Double): MirGraphicsFrame {
            val camera = mirCamera(1, 1, zoomConfig, layout, MapViewport(MapPoint(x, .5), 2.0))
            return transition.frame(MirTileFrame(camera, partial, true), camera)
        }
        assertSame(old.draws.single().image, pan(.5).draws.single().image)
        pan(.501)
        clock += 2.seconds
        assertSame(partial, pan(.502))
        assertSame(partial, pan(.503))
    }

    @Test fun zoomOutShowsNewCoverageWhenPreviousTilesCoverLessOfTheViewport() {
        val initial = mirCamera(1, 1, zoomConfig, layout, MapViewport(scale = 2.0))
        val zoomed = mirCamera(1, 1, zoomConfig, layout, MapViewport())
        val oldTile = quad(-128f, -128f, 128f, 128f, .5f)
        val old = MirGraphicsFrame(256, 256, List(5) { oldTile })
        val current = old.copy(draws = listOf(quad(0f, 0f, 256f, 256f, .5f)))
        val transition = MirTileTransition()
        transition.frame(MirTileFrame(initial, old, false), initial)
        assertSame(current, transition.frame(MirTileFrame(zoomed, current, true), zoomed))
    }

    @Test fun cameraAndPresentationAdvanceTogetherAndGestureInterruptsButtonZoom() = runTest {
        val renderer = MapRenderer()
        renderer.setContent(1, zoomConfig, emptyList())
        renderer.resize(layout)
        val job = launch { renderer.runMir() }
        try {
            runCurrent()
            renderer.controller.zoomIn()
            advanceTimeBy(130)
            val scene = assertNotNull(renderer.state.value.mir)
            assertTrue(scene.camera.viewport.scale > 1.0 && scene.camera.viewport.scale < 2.0)
            assertEquals(renderer.camera.value, scene.camera)
            renderer.controller.cancelMove()
            val manual = MapViewport(scale = 1.15)
            scene.move(manual)
            assertEquals(manual, renderer.state.value.mir?.camera?.viewport)
            advanceUntilIdle()
            assertEquals(manual, renderer.camera.value?.viewport)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test fun retainsViewportAcrossResizeAndDropsRetiredCommands() = runTest {
        val renderer = MapRenderer()
        renderer.setContent(7, MapConfig(TilePyramid(ZoomRange(0, 3))), emptyList())
        renderer.resize(IntSize(500,500))
        val job = launch { renderer.runMir() }
        runCurrent()
        val first = assertNotNull(renderer.camera.value)
        val moved = MapViewport(MapPoint(.3,.4), 2.0)
        renderer.controller.moveTo(first.session, 1, moved)
        advanceUntilIdle()
        assertEquals(moved, renderer.camera.value?.viewport)
        renderer.resize(IntSize(350,400))
        runCurrent()
        assertEquals(moved, renderer.camera.value?.viewport)
        renderer.controller.moveTo(first.session, 2, MapViewport())
        advanceUntilIdle()
        assertEquals(moved, renderer.camera.value?.viewport)
        renderer.clearContent()
        runCurrent()
        assertNull(renderer.camera.value)
        assertNull(renderer.state.value.mir)
        job.cancelAndJoin()
    }

    @Test fun oneAndTwoRasterLayersUseAdaptiveAdmissionWithoutInspection() = runTest {
        val renderer = MapRenderer()
        renderer.resize(layout)
        val job = launch { renderer.runMir() }
        try {
            for (count in 1..2) {
                val layers = List(count) { index ->
                    testLayer("layer-$index", opacity = if (index == 0) 1f else .5f) { TileReadResult.Missing }
                }
                renderer.setContent(count, config, layers)
                repeat(count) {
                    renderer.events.first { it.generation == count && it.event is MapEvent.TileMissing }
                }
                assertEquals(TileTrial.Adaptive, renderer.appliedTrial.value)
                assertFalse(renderer.inspection.active.value)
            }
        } finally {
            job.cancelAndJoin()
        }
        assertEquals(TileTrial.Standard, renderer.appliedTrial.value)
    }

    @Test fun opensAndReadsOnlyVisibleNonTransparentLayers() = runTest {
        val renderer = MapRenderer()
        val opened = mutableListOf<String>()
        val closed = mutableListOf<String>()
        fun layer(id: String, visible: Boolean = true, opacity: Float = 1f) = testLayer(
            id, visible = visible, opacity = opacity, onOpen = { opened += id }, onClose = { closed += id },
        ) { TileReadResult.Missing }

        renderer.setContent(7, config, listOf(layer("hidden", visible = false), layer("transparent", opacity = 0f),
            layer("visible", opacity = 0.5f)))
        renderer.resize(layout)
        val job = launch { renderer.runMir() }
        try {
            assertEquals(MapRendererEvent(7, MapEvent.TileMissing("visible", TileKey(0, 0, 0))),
                renderer.events.first { it.event !is MapEvent.ViewportChanged })
            assertEquals(listOf("visible"), opened)
        } finally {
            job.cancelAndJoin()
        }
        assertEquals(listOf("visible"), closed)
    }

    @Test fun replacingGenerationDrainsReadsAndClosesAllOldSourcesBeforeNewRead() = runTest {
        val renderer = MapRenderer()
        val oldStarted = List(2) { CompletableDeferred<Unit>() }
        val oldCancelled = List(2) { CompletableDeferred<Unit>() }
        val releaseReads = CompletableDeferred<Unit>()
        val lastCloseStarted = CompletableDeferred<Unit>()
        val releaseClose = CompletableDeferred<Unit>()
        val oldClosed = mutableListOf<Int>()
        val allClosed = CompletableDeferred<Unit>()
        val newOpened = CompletableDeferred<Unit>()
        val newReadAfterClose = CompletableDeferred<Boolean>()
        val oldLayers = oldStarted.indices.map { index ->
            testLayer("old-$index", onClose = {
                if (index == oldStarted.lastIndex) {
                    lastCloseStarted.complete(Unit)
                    releaseClose.await()
                }
                oldClosed += index
                if (oldClosed.size == oldStarted.size) allClosed.complete(Unit)
            }) {
                oldStarted[index].complete(Unit)
                try {
                    awaitCancellation()
                } catch (_: CancellationException) {
                    oldCancelled[index].complete(Unit)
                    withContext(NonCancellable) { releaseReads.await() }
                    TileReadResult.Failed(TileReadFailure.CLOSED)
                }
            }
        }
        val replacement = testLayer("new", onOpen = { newOpened.complete(Unit) }) {
            newReadAfterClose.complete(allClosed.isCompleted)
            TileReadResult.Missing
        }

        renderer.setContent(7, config, oldLayers)
        renderer.resize(layout)
        val job = launch { renderer.runMir() }
        try {
            oldStarted.forEach { it.await() }
            val oldSession = assertNotNull(renderer.camera.value).session

            renderer.setContent(8, config, listOf(replacement))
            oldCancelled.forEach { it.await() }
            assertTrue(oldClosed.isEmpty())
            assertFalse(newOpened.isCompleted)

            releaseReads.complete(Unit)
            lastCloseStarted.await()
            assertFalse(newOpened.isCompleted)
            assertFalse(newReadAfterClose.isCompleted)
            releaseClose.complete(Unit)

            assertTrue(newReadAfterClose.await())
            assertEquals(listOf(0, 1), oldClosed)
            assertEquals(MapRendererEvent(8, MapEvent.TileMissing("new", TileKey(0, 0, 0))),
                renderer.events.first { it.event !is MapEvent.ViewportChanged })
            val next = assertNotNull(renderer.state.first { it.mir?.camera?.generation == 8 }.mir)
            assertNotEquals(oldSession, next.camera.session)
        } finally {
            releaseReads.complete(Unit)
            releaseClose.complete(Unit)
            job.cancelAndJoin()
        }
    }

    @Test fun cancellingRunnerCancelsTheReadAndReleasesItsSource() = runTest {
        val renderer = MapRenderer()
        val reading = CompletableDeferred<Unit>()
        val readCancelled = CompletableDeferred<Unit>()
        var closeCount = 0
        var closeFollowedReadCancellation = false
        val layer = testLayer("visible", onClose = {
            closeCount++
            closeFollowedReadCancellation = readCancelled.isCompleted
        }) {
            reading.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                readCancelled.complete(Unit)
            }
        }

        renderer.setContent(7, config, listOf(layer))
        renderer.resize(layout)
        val job = launch { renderer.runMir() }
        try {
            reading.await()
            assertNotNull(renderer.camera.value)
        } finally {
            job.cancelAndJoin()
        }
        assertTrue(job.isCancelled)
        assertTrue(closeFollowedReadCancellation)
        assertEquals(1, closeCount)
        assertNull(renderer.camera.value)
        assertNull(renderer.state.value.mir)
    }

    @Test fun geometryOnlyPresentationProjectsPathsAndMatchesSharedCameraDestinations() = runTest {
        val renderer = MapRenderer()
        val bounded = config.copy(initialViewport = MapViewport(scale = 2.0), minScale = 1.5, maxScale = 4.0)
        renderer.setContent(7, bounded, emptyList())
        renderer.resize(layout)
        val job = launch { renderer.runMir() }
        try {
            runCurrent()
            val presentation = assertNotNull(renderer.state.value.mir)
            assertEquals(MapRendererState(mir = presentation), renderer.state.value)
            assertEquals(MirGraphicsFrame(layout.width, layout.height, emptyList()), presentation.frame)
            val path = MapPath("route", listOf(MapPoint(0.3, 0.5), MapPoint(0.7, 0.5)), Color.Blue)
            assertTrue(presentation.frame.withGeometry(presentation.camera, listOf(path), emptyList()).frame.draws.isNotEmpty())

            val center = assertNotNull(presentation.camera.point(layout.width / 2.0, layout.height / 2.0))
            presentation.tap(center)
            assertEquals(MapRendererEvent(7, MapEvent.Tap(center)), renderer.events.first { it.event is MapEvent.Tap })

            val camera = presentation.camera
            val point = MapPoint(0.4, 0.6)
            val accepted = listOf(MapViewport(point, 20.0) to 4.0, MapViewport(point, 0.5) to 1.5)
            for ((index, request) in accepted.withIndex()) {
                val (requested, scale) = request
                val expected = MapViewport(point, scale)
                assertEquals(expected, cameraDestination(camera, requested))
                val id = index + 10L
                renderer.controller.moveTo(camera.session, id, requested)
                val result = renderer.controller.results.first()
                assertEquals(expected, result.camera?.viewport)
                assertEquals(CameraMoveResult(id, camera.session, CameraMoveOutcome.COMPLETED, renderer.camera.value), result)
                assertEquals(expected, renderer.state.first { it.mir?.camera?.viewport == expected }.mir?.camera?.viewport)
            }
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test fun controllerRejectsStaleSessionsInvalidDestinationsAndDisabledZoom() = runTest {
        val renderer = MapRenderer()
        renderer.setContent(7, config, emptyList())
        renderer.resize(layout)
        val job = launch { renderer.runMir() }
        try {
            val original = assertNotNull(renderer.state.first { it.mir != null }.mir).camera
            val valid = MapViewport(MapPoint(0.25, 0.75), 2.0)
            val invalid = listOf(valid.copy(scale = Double.NaN), valid.copy(center = MapPoint(1.1, 0.5)))
            for ((index, requested) in invalid.withIndex()) {
                assertNull(cameraDestination(original, requested))
                val id = index + 20L
                renderer.controller.moveTo(original.session, id, requested)
                assertEquals(CameraMoveResult(id, original.session, CameraMoveOutcome.REJECTED, camera = null),
                    renderer.controller.results.first())
                assertEquals(original, renderer.camera.value)
            }

            renderer.setContent(8, config, emptyList())
            val replacement = assertNotNull(renderer.state.first { it.mir?.camera?.generation == 8 }.mir).camera
            assertNotEquals(original.session, replacement.session)
            assertNotNull(cameraDestination(replacement, valid))
            renderer.controller.moveTo(original.session, 22, valid)
            assertEquals(CameraMoveResult(22, original.session, CameraMoveOutcome.REJECTED, camera = null),
                renderer.controller.results.first())
            assertEquals(replacement, renderer.camera.value)

            renderer.setContent(9, config.copy(interactions = MapInteractions(zoom = false)), emptyList())
            val locked = assertNotNull(renderer.state.first { it.mir?.camera?.generation == 9 }.mir).camera
            assertNull(cameraDestination(locked, valid))
            renderer.controller.moveTo(locked.session, 23, valid)
            assertEquals(CameraMoveResult(23, locked.session, CameraMoveOutcome.REJECTED, camera = null),
                renderer.controller.results.first())
            assertEquals(locked, renderer.camera.value)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test fun failedMirSessionCannotHandleCommandsWhileClosingAndCanBeReplaced() = runTest {
        val renderer = MapRenderer()
        val closing = CompletableDeferred<Unit>()
        val finishClose = CompletableDeferred<Unit>()
        val levels = setOf(0)
        var failPlanning = false
        val fault = object : Set<Int> by levels {
            override fun iterator(): Iterator<Int> {
                check(!failPlanning) { "fixture cannot snapshot available levels" }
                return levels.iterator()
            }
        }
        val failingConfig = config.copy(availableLevels = fault)
        val layer = testLayer("closing", onClose = {
            closing.complete(Unit)
            finishClose.await()
        }) { TileReadResult.Missing }

        failPlanning = true
        renderer.setContent(7, failingConfig, listOf(layer))
        renderer.resize(layout)
        val job = launch { renderer.runMir() }
        try {
            closing.await()
            assertIs<MapEvent.ViewportChanged>(renderer.events.first().event)
            assertEquals(MapRendererEvent(7, MapEvent.Unavailable(MapUnavailableReason.INITIALIZATION)),
                renderer.events.first())

            val unexpectedEvent = async { renderer.events.first() }
            try {
                renderer.controller.zoomIn()
                runCurrent()
                assertNull(renderer.camera.value)
                assertNull(renderer.state.value.mir)
                assertFalse(unexpectedEvent.isCompleted)
            } finally {
                unexpectedEvent.cancelAndJoin()
            }

            finishClose.complete(Unit)
            renderer.setContent(8, config, emptyList())
            val replacement = assertNotNull(renderer.state.first { it.mir?.camera?.generation == 8 }.mir)
            assertEquals(config.initialViewport, replacement.camera.viewport)
        } finally {
            finishClose.complete(Unit)
            job.cancelAndJoin()
        }
    }

    private val config = MapConfig(TilePyramid(ZoomRange(0, 0)))
    private val layout = IntSize(256, 256)

    private fun testLayer(
        id: String,
        visible: Boolean = true,
        opacity: Float = 1f,
        onOpen: () -> Unit = {},
        onClose: suspend () -> Unit = {},
        readTile: suspend (TileKey) -> TileReadResult,
    ) = TileLayer(id, TileSourceFactory {
        onOpen()
        object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult = readTile(key)
            override suspend fun close() = onClose()
        }
    }, opacity = opacity, visible = visible)
}
