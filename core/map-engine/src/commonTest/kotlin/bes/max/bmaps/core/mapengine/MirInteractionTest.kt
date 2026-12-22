/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.core.mapengine.integration.MirButtonZoom
import bes.max.bmaps.core.mapengine.integration.composeMarkers

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.mirGestureViewport
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapMarkerArtwork
import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.MapMarkerPose
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.overlay.MapPhotoShape
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.dispatchMapHold
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.render.mirHitMarker
import bes.max.bmaps.core.mapengine.render.mirHitPath
import bes.max.bmaps.core.mapengine.render.mirMarkerBounds
import bes.max.bmaps.core.mapengine.camera.mirScreenPosition
import bes.max.bmaps.core.mapengine.camera.mirTapPosition
import bes.max.bmaps.core.mapengine.render.withGeometry
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MirInteractionTest {
    private val camera = MapCameraSnapshot(
        session = 1,
        pyramid = TilePyramid(ZoomRange(0, 40)),
        viewport = MapViewport(MapPoint(0.5, 0.5), 2.0),
        visibleWindow = MapWindow(0.25, 0.375, 0.75, 0.625),
        layout = IntSize(800, 200),
        fitScale = 1e-8,
        maxScale = 4.0,
    )

    @Test fun heldPointUsesRotatedProjectionAndIgnoresOutsideTouches() {
        val rotated = camera.copy(viewport = camera.viewport.copy(rotation = 90.0))
        val point = MapPoint(0.53125, 0.4375)
        val hits = mutableListOf<MapPoint>()
        dispatchMapHold(rotated, mirScreenPosition(rotated, point), hits::add)
        dispatchMapHold(camera.copy(layout = IntSize.Zero), Offset.Zero, hits::add)
        assertEquals(listOf(point), hits)
    }

    @Test fun projectedMarkerAndTapUseTheSameVisibleWindow() {
        val point = MapPoint(0.625, 0.4375)
        val pixel = Offset(600f, 50f)
        assertEquals(pixel, mirScreenPosition(camera, point))
        assertEquals(point, mirTapPosition(camera, pixel))
        val letterboxed = camera.copy(visibleWindow = MapWindow(-0.5, 0.0, 1.5, 1.0))
        assertNull(mirTapPosition(letterboxed, Offset(100f, 100f)))
        assertNull(mirTapPosition(camera.copy(layout = IntSize.Zero), pixel))
    }

    @Test fun draggingMovesTheCameraOppositeTheFingerInWindowUnits() {
        val start = Offset(400f, 100f)
        val end = Offset(480f, 80f)
        val result = mirGestureViewport(camera, MapInteractions(), start, end, 1f)
        assertEquals(0.45, result.center.x, 1e-12)
        assertEquals(0.525, result.center.y, 1e-12)
        assertEquals(2.0, result.scale)
        assertEquals(camera.viewport, mirGestureViewport(camera, MapInteractions(pan = false), start, end, 1f))
    }

    @Test fun honorFitPanKeepsWidthCenteredWhileMovingVertically() {
        val fit = portraitCamera()
        val start = Offset(1000f, 1500f)
        val result = mirGestureViewport(fit, MapInteractions(), start, start + Offset(-692f, 180f), 1f)

        assertEquals(0.5, result.center.x, 1e-12)
        assertEquals(0.40625, result.center.y, 1e-12)
        assertEquals(1.0, result.scale)
        val moved = portraitCamera(result).visibleWindow
        assertEquals(0.0, moved.left, 1e-12)
        assertEquals(1.0, moved.right, 1e-12)
    }

    @Test fun purelyVerticalDragPreservesAProgrammaticHorizontalCenter() {
        val fit = portraitCamera(MapViewport(MapPoint(0.65, 0.5)))
        val next = mirGestureViewport(fit, MapInteractions(), Offset(960f, 1500f), Offset(960f, 1680f), 1f)
        assertEquals(MapPoint(0.65, 0.40625), next.center)
    }

    @Test fun dragStopsAtLetterboxAndContentEdgesOnEitherSide() {
        val start = Offset(960f, 1500f)
        val downRight = Offset(3000f, 3000f)
        val upLeft = Offset(-1000f, -1000f)
        fun drag(camera: MapCameraSnapshot, end: Offset) = mirGestureViewport(camera, MapInteractions(), start, end, 1f).center

        val fit = portraitCamera()
        assertEquals(MapPoint(0.5, 0.21875), drag(fit, downRight))
        assertEquals(MapPoint(0.5, 0.78125), drag(fit, upLeft))
        val zoomed = portraitCamera(MapViewport(scale = 2.0))
        assertEquals(MapPoint(0.25, 0.390625), drag(zoomed, downRight))
        assertEquals(MapPoint(0.75, 0.609375), drag(zoomed, upLeft))
    }

    @Test fun pinchUsesBoundsAtTheResultingScale() {
        val focalPoint = Offset(1440f, 1500f)
        val zoomed = mirGestureViewport(portraitCamera(), MapInteractions(), focalPoint, focalPoint, 2f)
        assertEquals(MapViewport(MapPoint(0.625, 0.5), 2.0), zoomed)
        assertEquals(MapViewport(), mirGestureViewport(portraitCamera(zoomed), MapInteractions(), focalPoint, focalPoint, 0.5f))
    }

    @Test fun disabledAndClampedGesturesLeaveProgrammaticCenterAlone() {
        val requested = MapViewport(MapPoint(0.65, 0.5))
        val fit = portraitCamera(requested)
        val start = Offset(1000f, 1500f)
        val end = Offset(1100f, 1300f)
        assertEquals(requested, mirGestureViewport(fit, MapInteractions(pan = false, zoom = false), start, end, 2f))
        assertEquals(requested, mirGestureViewport(fit, MapInteractions(pan = false), start, end, 0.5f))
    }

    private fun portraitCamera(viewport: MapViewport = MapViewport()): MapCameraSnapshot =
        mirCamera(1, 0, MapConfig(TilePyramid(ZoomRange(0, 3))), IntSize(1920, 3000), viewport)

    @Test fun repeatedOffCenterPinchKeepsTheSameWorldPointUnderBothFingersMidpoint() {
        val config = MapConfig(TilePyramid(ZoomRange(0, 20)))
        val size = IntSize(1920, 3000)
        var snapshot = mirCamera(1, 1, config, size, MapViewport(scale = 8.0))
        val midpoint = Offset(670f, 1160f)
        val anchor = assertNotNull(mirTapPosition(snapshot, midpoint))
        repeat(70) { step ->
            val ratio = (161f + step * 2f) / (159f + step * 2f)
            val viewport = mirGestureViewport(snapshot, MapInteractions(), midpoint, midpoint, ratio)
            assertTrue(viewport.scale > snapshot.viewport.scale)
            snapshot = mirCamera(1, 1, config, size, viewport)
            assertTrue((mirScreenPosition(snapshot, anchor) - midpoint).getDistance() < 0.01f)
        }
    }

    @Test fun movingPinchKeepsTheOriginalPointUnderTheNewCentroidAtClampedScale() {
        val previous = Offset(600f, 50f)
        val current = Offset(680f, 30f)
        val result = mirGestureViewport(camera, MapInteractions(), previous, current, 8f)
        assertEquals(4.0, result.scale)
        assertEquals(0.5375, result.center.x, 1e-12)
        assertEquals(0.48125, result.center.y, 1e-12)
        assertEquals(camera.viewport, mirGestureViewport(camera, MapInteractions(zoom = false), previous, previous, 8f))
    }

    @Test fun nearbyTapChoosesNearestDrawnCenterOnlyAfterExactPickingMisses() {
        val image = MapMarkerImage.photo(null, MapPhotoShape.CIRCLE)
        val a = MapMarker("a", MapPoint(.5, .5), "", Color.White, "", MapMarkerAnchor.CENTER,
            gpu = true, artwork = MapMarkerArtwork(image, 12f))
        val b = a.copy(id = "b", zIndex = 5f, artwork = MapMarkerArtwork(image, 12f, MapMarkerPose(offsetX = 30f)))
        fun hit(x: Float, y: Float, markers: List<MapMarker> = listOf(a, b)) =
            mirHitMarker(camera, markers, emptyMap(), Offset(x, y), 24f)
        assertEquals(a, hit(413f, 100f))
        assertEquals(b, hit(418f, 100f))
        assertNull(hit(400f, 125f))
        assertNull(mirHitMarker(camera, listOf(a), emptyMap(), Offset(413f, 100f)))
        val large = a.copy(artwork = MapMarkerArtwork(image, 52f))
        assertEquals(large, hit(420f, 100f, listOf(large, b)))
        val pin = a.copy(anchor = MapMarkerAnchor.BOTTOM_CENTER, artwork = MapMarkerArtwork(image, 34f))
        assertEquals(pin, hit(420f, 83f, listOf(pin)))
        assertNull(hit(400f, 110f, listOf(pin)))
    }

    @Test fun markerPickingUsesTheActualPhotoBounds() {
        val image = MapMarkerImage.photo(null, MapPhotoShape.CIRCLE)
        val pin = MapMarker("photo", MapPoint(.5,.5), "", Color.White, "", MapMarkerAnchor.CENTER,
            gpu = true, artwork = MapMarkerArtwork(image, 100f))
        assertEquals(pin, mirHitMarker(camera, listOf(pin), emptyMap(), Offset(425f, 100f)))
        assertNull(mirHitMarker(camera, listOf(pin), emptyMap(), Offset(357f, 57f)))
    }

    @Test fun markerPickingUsesMeasuredAnchorBoundsAndZOrder() {
        val pin = MapMarker("pin", MapPoint(0.5, 0.5), "", Color.Red, "")
        val badge = pin.copy(id = "badge", anchor = MapMarkerAnchor.CENTER, zIndex = 1f)
        val size = IntSize(40, 20)
        assertEquals(Rect(380f, 80f, 420f, 100f), mirMarkerBounds(camera, pin, size))
        assertEquals(Rect(380f, 90f, 420f, 110f), mirMarkerBounds(camera, badge, size))
        val markers = listOf(badge, pin)
        val sizes = markers.associate { it.id to size }
        assertEquals(badge, mirHitMarker(camera, markers, sizes, Offset(400f, 95f)))
        assertEquals(pin, mirHitMarker(camera, markers, sizes, Offset(400f, 85f)))
        assertNull(mirHitMarker(camera, markers, sizes, Offset(425f, 92f)))
    }

    private fun geometry(paths: List<MapPath>) = MirGraphicsFrame(camera.layout.width, camera.layout.height, emptyList())
        .withGeometry(camera, paths, emptyList())

    @Test fun surfaceOverlayOnlyComposesAdmittedNonGpuMarkersInInputOrder() {
        val badge = MapMarker("badge", MapPoint(.5, .5), "", Color.Red, "", zIndex = 5f)
        val pin = badge.copy(id = "pin", gpu = true)
        val label = badge.copy(id = "label", zIndex = 1f)
        val frame = MirGraphicsFrame(camera.layout.width, camera.layout.height, emptyList())
            .withGeometry(camera, emptyList(), listOf(badge, pin, label))
        assertEquals(listOf(badge, label), frame.composeMarkers())
        assertEquals(listOf(badge, pin, label), frame.markers)
        assertEquals(pin, mirHitMarker(camera, frame.markers, emptyMap(), Offset(400f, 92f)))
        val sizes = mapOf(label.id to IntSize(40, 20))
        assertEquals(label, mirHitMarker(camera, frame.markers, sizes, Offset(400f, 92f)))
    }

    @Test fun composeWinsOverGpuAndLaterEqualZMarkersWinWithinEachLayer() {
        val badge = MapMarker("badge", MapPoint(.5, .5), "", Color.Red, "", MapMarkerAnchor.CENTER, -2f)
        val laterBadge = badge.copy(id = "later badge")
        val pin = badge.copy(id = "pin", gpu = true, zIndex = 99f)
        val laterPin = pin.copy(id = "later pin")
        val markers = listOf(badge, pin, laterBadge, laterPin)
        val sizes = mapOf(badge.id to IntSize(4, 4), laterBadge.id to IntSize(4, 4))
        assertEquals(laterBadge, mirHitMarker(camera, markers, sizes, Offset(400f, 100f)))
        assertEquals(laterPin, mirHitMarker(camera, markers, sizes, Offset(405f, 100f)))
    }

    @Test fun transparentCornersOfCenteredAndBottomPinsMiss() {
        for (anchor in listOf(MapMarkerAnchor.CENTER, MapMarkerAnchor.BOTTOM_CENTER)) {
            val pin = MapMarker("pin", MapPoint(.5, .5), "", Color.Red, "", anchor, gpu = true)
            val y = if (anchor == MapMarkerAnchor.CENTER) 100f else 92f
            fun hit(x: Float, dy: Float) = mirHitMarker(camera, listOf(pin), emptyMap(), Offset(400f + x, y + dy))
            for (dx in listOf(-7f, 7f)) for (dy in listOf(-7f, 7f)) assertNull(hit(dx, dy))
            assertEquals(pin, hit(7f, 0f))
        }
    }

    @Test fun strokePickingMeasuresScreenPixelsAndStopsAtSegmentEnds() {
        val line = MapPath("line", listOf(MapPoint(0.375, 0.5), MapPoint(0.625, 0.5)), Color.Red)
        val hiddenFromPicking = line.copy(id = "guide", clickable = false, zIndex = 9f)
        val paths = listOf(line, hiddenFromPicking)
        assertEquals(line, mirHitPath(geometry(paths), Offset(400f, 105f), 6f))
        assertNull(mirHitPath(geometry(paths), Offset(400f, 107f), 6f))
        assertNull(mirHitPath(geometry(paths), Offset(610f, 100f), 6f))
    }

    @Test fun polygonInteriorIsPickableOnlyWhenFilled() {
        val polygon = MapPath("area", listOf(MapPoint(0.375, 0.4375), MapPoint(0.625, 0.4375),
            MapPoint(0.5, 0.5625)), Color.Red, filled = true)
        val inside = Offset(400f, 100f)
        assertEquals(polygon, mirHitPath(geometry(listOf(polygon)), inside, 3f))
        assertNull(mirHitPath(geometry(listOf(polygon.copy(filled = false))), inside, 3f))
        assertNull(mirHitPath(geometry(listOf(polygon)), Offset(210f, 140f), 3f))
    }

    @Test fun buttonZoomInterpolatesInLogSpaceAndKeepsTheCenter() = runTest {
        val frames = Channel<Long>(Channel.UNLIMITED)
        val zoom = MirButtonZoom { frames.receive() }
        val start = camera.viewport.copy(scale = 1.0)
        val displayed = mutableListOf<MapViewport>()
        val animation = launch { zoom.animate(camera.copy(viewport = start), 2.0, displayed::add) }
        frames.send(0L)
        frames.send(120_000_000L)
        runCurrent()
        assertEquals(sqrt(2.0), displayed.single().scale, 1e-12)
        assertEquals(start.center, displayed.single().center)
        assertFalse(animation.isCompleted)
        frames.send(240_000_000L)
        animation.join()
        assertEquals(start.copy(scale = 2.0), displayed.last())
    }

    @Test fun rapidButtonTapsAccumulateFromThePendingTargetAndClamp() = runTest {
        val frames = Channel<Long>(Channel.UNLIMITED)
        val zoom = MirButtonZoom { frames.receive() }
        val start = camera.copy(viewport = camera.viewport.copy(scale = 1.0), maxScale = 3.0)
        var displayed = start.viewport
        val first = launch { zoom.animate(start, 2.0) { displayed = it } }
        frames.send(0L)
        frames.send(120_000_000L)
        runCurrent()
        first.cancelAndJoin()
        val midpoint = displayed

        val second = launch { zoom.animate(start.copy(viewport = midpoint), 2.0) { displayed = it } }
        frames.send(140_000_000L)
        frames.send(260_000_000L)
        runCurrent()
        assertEquals(sqrt(midpoint.scale * 3.0), displayed.scale, 1e-12)
        frames.send(380_000_000L)
        second.join()
        assertEquals(start.viewport.copy(scale = 3.0), displayed)
    }

    @Test fun cancellingButtonZoomDropsItsTargetBeforeTheNextTap() = runTest {
        val frames = Channel<Long>(Channel.UNLIMITED)
        val zoom = MirButtonZoom { frames.receive() }
        val start = camera.copy(viewport = camera.viewport.copy(scale = 1.0))
        val displayed = mutableListOf<MapViewport>()
        val interrupted = launch { zoom.animate(start, 2.0, displayed::add) }
        frames.send(0L)
        frames.send(120_000_000L)
        runCurrent()
        zoom.cancel()
        frames.send(240_000_000L)
        interrupted.join()
        assertEquals(1, displayed.size)

        val moved = start.viewport.copy(center = MapPoint(0.3, 0.6), scale = 1.25)
        val next = launch { zoom.animate(start.copy(viewport = moved), 2.0, displayed::add) }
        frames.send(260_000_000L)
        frames.send(500_000_000L)
        next.join()
        assertEquals(moved.copy(scale = 2.5), displayed.last())
    }

    @Test fun frameWaitUsesTheBoundClockAndFallsBackWhenItDetaches() = runTest {
        val renderer = MapRenderer()
        val frames = Channel<Long>(Channel.UNLIMITED)
        val detach = renderer.bindFrameClock(object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(frames.receive())
        })

        val first = async { renderer.nextFrameNanos() }
        runCurrent()
        assertFalse(first.isCompleted)
        frames.send(1_000_000_000L)
        val start = first.await()
        val second = async { renderer.nextFrameNanos() }
        frames.send(1_020_000_000L)
        val next = second.await()
        assertEquals(20_000_000L, next - start)

        val waiting = async { renderer.nextFrameNanos() }
        runCurrent()
        detach()
        runCurrent()
        assertFalse(waiting.isCompleted)
        advanceTimeBy(16)
        runCurrent()
        assertTrue(waiting.await() > next)
    }
}
