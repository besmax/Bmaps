/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapController

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.MirReleaseMotion
import bes.max.bmaps.core.mapengine.camera.MirTwist
import bes.max.bmaps.core.mapengine.camera.centerInside
import bes.max.bmaps.core.mapengine.camera.mapPosition
import bes.max.bmaps.core.mapengine.camera.mirGestureFling
import bes.max.bmaps.core.mapengine.camera.mirGestureViewport
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.camera.withViewport
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.camera.mirScreenPosition
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MirGestureTest {
    @Test fun delayedFirstMoveOnHonorDoesNotReverseALeftSwipe() {
        val motion = MirReleaseMotion(0)
        motion.sample(49, Offset(-62.7764f, 0f), true)
        motion.sample(66, Offset(-260.8379f, 0f), true)
        motion.sample(80, Offset(-320f, 0f), true)
        assertEquals(Offset(-4000f, 0f), motion.release(82, 8000f))
    }

    @Test fun coalescedFastSwipesUseTheMovementIntervalWithoutDuplicateUp() {
        for (sign in listOf(1f, -1f)) {
            val motion = MirReleaseMotion(1000)
            for ((ms, x) in listOf(26 to 112f, 43 to 176f, 61 to 244.8945f, 81 to 320f)) {
                motion.sample(1000L + ms, Offset(sign * x, 0f), true)
            }
            assertEquals(sign * 3950.617f, motion.release(1082, 8000f).x, .1f)
            assertEquals(sign * 3000f, motion.release(1082, 3000f).x)
            assertEquals(Offset.Zero, motion.release(1241, 8000f))
        }
    }

    @Test fun reversalDiscardsOutwardMomentumAndPinchCannotLaunchAPan() {
        val motion = MirReleaseMotion(0)
        motion.sample(20, Offset(80f, 0f), true)
        motion.sample(40, Offset(160f, 0f), true)
        motion.sample(60, Offset(120f, 0f), true)
        motion.sample(80, Offset(80f, 0f), true)
        assertEquals(Offset(-2000f, 0f), motion.release(81, 8000f))
        motion.sample(90, Offset(78f, 0f), false)
        motion.sample(100, Offset(75f, 0f), true)
        assertEquals(Offset.Zero, motion.release(101, 8000f))
        motion.sample(120, Offset(55f, 0f), true)
        assertEquals(Offset(-1000f, 0f), motion.release(121, 8000f))
    }

    @Test fun stationaryTailAndDuplicateTimestampsDoNotCreateAFling() {
        val motion = MirReleaseMotion(0)
        motion.sample(30, Offset(120f, 0f), true)
        motion.sample(30, Offset(125f, 0f), true)
        motion.sample(70, Offset(125f, 0f), true)
        assertEquals(Offset.Zero, motion.release(80, 8000f))
    }

    @Test fun experimentalReleaseUsesDensityAndPreservesDiagonalDirection() = runTest {
        for (density in listOf(1f, 2.5f)) for (hz in listOf(60, 120)) {
            var now = 0L
            var last = camera.viewport
            mirGestureFling(camera, enabled, Offset(240f, -320f) * density,
                { now += 1_000_000_000L / hz; now }, { true }, adaptiveDensity = density) { last = it }
            assertEquals(18.0, (0.5 - last.center.x) * 1600 / density, 0.001)
            assertEquals(-24.0, (0.5 - last.center.y) * 1600 / density, 0.001)
        }
    }

    @Test fun experimentalReleaseStopsWhenAnotherCommandOwnsTheCamera() = runTest {
        var now = 0L
        var moves = 0
        kotlin.test.assertFailsWith<kotlinx.coroutines.CancellationException> {
            mirGestureFling(camera, enabled, Offset(900f, 0f),
                { now += 16_000_000L; now }, { moves == 0 }, adaptiveDensity = 2f) { moves++ }
        }
        assertEquals(1, moves)
    }

    @Test fun accidentalTwistsStayNorthAndCommandsRetireMomentum() {
        val twist = MirTwist()
        repeat(5) { assertEquals(0f, twist.delta(.5f)) }
        assertTrue(twist.delta(5f) > 0f)
        assertEquals(-1f, twist.delta(-1f))
        val controller = MapController()
        val before = controller.inputRevision
        controller.zoomIn()
        assertTrue(before != controller.inputRevision)
        val zoom = controller.inputRevision
        controller.moveTo(1, 2, MapViewport())
        assertTrue(zoom != controller.inputRevision)
    }

    private val camera = MapCameraSnapshot(
        session = 1,
        pyramid = TilePyramid(ZoomRange(0, 20)),
        viewport = MapViewport(scale = 2.0),
        visibleWindow = MapWindow(0.25, 0.4375, 0.75, 0.5625),
        layout = IntSize(800, 200),
        fitScale = 1e-8,
        maxScale = 4.0,
    )
    private val enabled = MapInteractions(rotation = true)
    private val center = Offset(400f, 100f)

    private val offline = enabled.copy(cameraBounds = MapCameraBounds.CenterInside)

    @Test fun minimumScaleFitsTheSavedFootprintRatherThanItsParent() {
        val grid = TilePyramid(ZoomRange(9,17), contentBounds = MapWindow(.25,.25,.375,.5))
        val config = MapConfig(grid)
        val center = MapPoint(.3125, .375)
        val portrait = mirCamera(1,1,config, IntSize(512,1024), MapViewport(center))
        assertEquals(8.0, portrait.minScale)
        assertEquals(grid.contentBounds, portrait.visibleWindow)
        val landscape = mirCamera(1,1,config, IntSize(1024,512), MapViewport(center))
        assertEquals(4.0, landscape.minScale)
        assertEquals(.25, landscape.visibleWindow.top)
        assertEquals(.5, landscape.visibleWindow.bottom)
        assertEquals(2.0, mirCamera(1,1,config.copy(maxScale = 2.0), IntSize(512,1024), MapViewport(center)).minScale)
    }

    @Test fun elasticReleaseStopsAtSavedContentInsideTheBaseTile() = runTest {
        val frame = camera.copy(pyramid = camera.pyramid.copy(contentBounds = MapWindow(.4, .45, .6, .55)))
        val elastic = offline.copy(elasticOverscroll = true)
        val drag = mirGestureViewport(frame, elastic, center, center + Offset(600f, 600f), 1f)
        assertTrue(drag.center.x < .4 && drag.center.y < .45)
        var last = drag
        var now = 0L
        mirGestureFling(frame.withViewport(drag), elastic, Offset.Zero, { now += 16_000_000L; now }) { last = it }
        assertEquals(MapPoint(.4,.45), last.center)
        assertEquals(MapPoint(.6,.55), mirGestureViewport(frame, offline, center, center - Offset(600f,600f), 1f).center)
    }

    @Test fun everyCornerCanReachCrosshairAtFitScale() {
        for (rotation in listOf(0.0, 77.0, 180.0)) {
            val view = mirCamera(1, 1, MapConfig(camera.pyramid), camera.layout, MapViewport(rotation = rotation))
            for (x in listOf(0.0, 1.0)) for (y in listOf(0.0, 1.0)) {
                val corner = MapPoint(x, y)
                val drag = (center - view.screenPosition(corner)) * 2f
                val next = mirGestureViewport(view, offline, center, center + drag, 1f)
                assertEquals(corner, next.center)
                assertEquals(corner, view.withViewport(next).mapPosition(center))
            }
        }
    }

    @Test fun centerBoundedFlingRetainsRotationAndReachesEdge() = runTest {
        val rotated = camera.withViewport(camera.viewport.copy(rotation = 90.0))
        var now = 0L
        var last = rotated.viewport
        mirGestureFling(rotated, offline, Offset(8000f, 0f), { now += 16_000_000L; now }) { last = it }
        assertEquals(MapViewport(MapPoint(.5, 1.0), 2.0, 90.0), last)
    }

    private val elastic = offline.copy(elasticOverscroll = true)

    @Test fun resistanceIsOptInAndDoesNotDisturbInteriorPinchFocus() {
        val pixel = Offset(435f, 90f)
        val moved = mirGestureViewport(camera, elastic, pixel, center, 1.5f, 23f)
        assertEquals(mirGestureViewport(camera, enabled, pixel, center, 1.5f, 23f), moved)
        val far = Offset(4000f, 100f)
        assertEquals(0.0, mirGestureViewport(camera, offline, center, far, 1f).center.x)
        assertEquals(.25, mirGestureViewport(camera, enabled.copy(elasticOverscroll = true), center, far, 1f).center.x)
    }

    @Test fun elasticCornerSettlesExactlyEvenWithoutFlingVelocity() = runTest {
        val start = camera.withViewport(camera.viewport.copy(rotation = 90.0))
        val drag = mirGestureViewport(start, elastic, center, Offset(5000f, 5000f), 1f)
        assertTrue(drag.center.x < 0 && drag.center.y > 1)
        val edge = MapPoint(0.0, 1.0)
        val frame = start.withViewport(drag)
        assertTrue((frame.screenPosition(edge) - center).getDistance() < 60f)
        var now = 0L
        var last = drag
        mirGestureFling(frame, elastic, Offset.Zero, { now += 16_000_000L; now }) {
            assertTrue(it.center.x >= last.center.x && it.center.y <= last.center.y)
            last = it
        }
        assertEquals(drag.copy(center = edge), last)
        assertTrue(now in 100_000_000L..400_000_000L)
    }

    @Test fun flingAlongAnOverscrolledEdgeContinuesWhileTheNormalAxisReturns() = runTest {
        val drag = mirGestureViewport(camera, elastic, center, Offset(1500f, 100f), 1f)
        var now = 0L
        var last = drag
        mirGestureFling(camera.withViewport(drag), elastic, Offset(1000f, 400f),
            { now += 16_000_000L; now }) { last = it }
        assertEquals(0.0, last.center.x)
        assertTrue(last.center.y in 0.449..0.452)
    }

    @Test fun cancelledReleaseSettlesOnlyWhileItOwnsTheCamera() = runTest {
        val drag = camera.withViewport(MapViewport(MapPoint(-.01, .5), 2.0))
        for (superseded in listOf(false, true)) {
            val updates = Channel<MapViewport>(Channel.UNLIMITED)
            val frames = Channel<Long>()
            var current = true
            val job = launch {
                mirGestureFling(drag, elastic, Offset.Zero, { frames.receive() }, { current }) { updates.trySend(it) }
            }
            frames.send(0L)
            frames.send(16_000_000L)
            assertTrue(!updates.receive().center.isValid)
            current = !superseded
            job.cancel()
            job.join()
            assertEquals(if (superseded) null else drag.viewport.centerInside(), updates.tryReceive().getOrNull())
        }
    }

    @Test fun inwardFlingDoesNotAddSpringSpeedToFingerVelocity() = runTest {
        val drag = camera.withViewport(MapViewport(MapPoint(-.01, .5), 2.0))
        var now = 0L
        val updates = mutableListOf<MapViewport>()
        mirGestureFling(drag, elastic, Offset(-1500f, 0f), { now += 16_000_000L; now }, updates::add)
        val firstPixels = (updates.first().center.x - drag.viewport.center.x) * 1600
        assertTrue(firstPixels in 22.0..24.0)
        assertTrue(updates.zipWithNext().all { (a, b) -> b.center.x >= a.center.x })
    }

    @Test fun clockwiseProjectionAndPanUseScreenAxes() {
        val rotated = camera.withViewport(camera.viewport.copy(rotation = 90.0))
        assertEquals(Offset(400f, 150f), mirScreenPosition(rotated, MapPoint(0.53125, 0.5)))
        val moved = mirGestureViewport(rotated, MapInteractions(), center, Offset(480f, 100f), 1f)
        assertEquals(0.5, moved.center.x, 1e-12)
        assertEquals(0.55, moved.center.y, 1e-12)
        assertEquals(90.0, moved.rotation)
    }

    @Test fun movingPinchAndTwistPreserveFocusAcrossNorthAndScaleLimit() {
        var frame = camera.withViewport(camera.viewport.copy(rotation = 359.0))
        val anchor = MapPoint(0.525, 0.48)
        var previous = mirScreenPosition(frame, anchor)
        for (i in 1..16) {
            val current = previous + Offset(2f, -1f)
            val next = mirGestureViewport(frame, enabled, previous, current, 1.2f, 3f)
            frame = frame.withViewport(next)
            assertTrue((mirScreenPosition(frame, anchor) - current).getDistance() < 0.001f)
            previous = current
        }
        assertEquals(4.0, frame.viewport.scale)
        assertEquals(47.0, frame.viewport.rotation)
    }

    @Test fun disabledAxesIgnoreTheirDeltas() {
        val locked = MapInteractions(pan = false, zoom = false)
        val start = Offset(440f, 100f)
        assertEquals(camera.viewport, mirGestureViewport(camera, locked, start, center, 2f, -90f))
        val next = mirGestureViewport(camera, locked.copy(rotation = true), start, center, 2f, -90f)
        assertEquals(270.0, next.rotation)
        assertEquals(2.0, next.scale)
        assertEquals(start, mirScreenPosition(camera.withViewport(next), MapPoint(0.525, 0.5)))
    }

    @Test fun flingSlowsAndCancellationStopsFurtherUpdates() = runTest {
        val frames = Channel<Long>()
        val updates = mutableListOf<MapViewport>()
        val fling = launch {
            mirGestureFling(camera, enabled, Offset(1000f, 0f), { frames.receive() }, updates::add)
        }
        for (i in 0..3) frames.send(i * 16_000_000L)
        fling.cancel()
        fling.join()
        assertTrue(updates.size in 2..3)
        val first = camera.viewport.center.x - updates[0].center.x
        val second = updates[0].center.x - updates[1].center.x
        assertTrue(first > second && second > 0)
    }

    @Test fun rotatedFlingStopsAtTheProjectedEdge() = runTest {
        val rotated = camera.withViewport(camera.viewport.copy(rotation = 90.0))
        var now = 0L
        var last = rotated.viewport
        mirGestureFling(rotated, enabled, Offset(4000f, 0f), { now += 16_000_000L; now }) { last = it }
        assertEquals(0.5, last.center.x, 1e-12)
        assertEquals(0.75, last.center.y, 1e-12)
        assertEquals(90.0, last.rotation)
        assertTrue(now < 500_000_000L)
    }

    @Test fun disabledPanNeverStartsInertia() = runTest {
        mirGestureFling(camera, enabled.copy(pan = false), Offset(1000f, 0f),
            { error("Unexpected frame") }, { error("Unexpected move") })
    }
}
