/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.feature.viewer.lab.MirLabCamera.Pane
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MirLabCameraTest {
    private val reference = IntSize(400, 200)
    private val smaller = IntSize(300, 150)
    private val pyramid = TilePyramid(ZoomRange(1, 4), columns = 2)

    @Test
    fun translatesBothPanesToTheSameGroundResolutionAndLandmarkOffset() {
        val camera = camera()
        val commands = camera.setPane(Pane.Secondary, smaller)

        assertEquals(setOf(Pane.Primary, Pane.Secondary), commands.map { it.pane }.toSet())
        assertEquals(1, commands.map { it.revision }.distinct().size)
        assertEquals(2.0, assertNotNull(camera.viewportFor(Pane.Primary)).scale, 1e-12)
        assertEquals(8.0 / 3.0, assertNotNull(camera.viewportFor(Pane.Secondary)).scale, 1e-12)
        val landmark = MapPoint(0.625, 0.625)
        assertEquals(Offset(300f, 150f), camera.project(Pane.Primary, landmark))
        assertEquals(Offset(250f, 125f), camera.project(Pane.Secondary, landmark))
    }

    @Test
    fun offCenterPinchAndReversalFromEitherPaneKeepTheSameWorldFocalPoint() {
        val primary = pairedCamera()
        val secondary = pairedCamera()
        val primaryStart = Offset(280f, 70f)
        val primaryEnd = Offset(242f, 82f)
        val paneOffset = Offset(50f, 25f)
        val focal = MapPoint(0.6, 0.425)

        primary.gesture(Pane.Primary, primaryStart, primaryEnd, 1.5f)
        secondary.gesture(Pane.Secondary, primaryStart - paneOffset, primaryEnd - paneOffset, 1.5f)

        assertEquals(primary.viewport, secondary.viewport)
        assertEquals(3.0, primary.viewport.scale, 1e-12)
        assertEquals(0.565, primary.viewport.center.x, 1e-12)
        assertEquals(0.455, primary.viewport.center.y, 1e-12)
        assertEquals(primaryEnd, primary.project(Pane.Primary, focal))
        assertEquals(primaryEnd - paneOffset, primary.project(Pane.Secondary, focal))

        primary.gesture(Pane.Secondary, primaryEnd - paneOffset, primaryStart - paneOffset, 2f / 3f)
        assertEquals(2.0, primary.viewport.scale, 1e-6)
        assertEquals(0.5, primary.viewport.center.x, 1e-7)
        assertEquals(0.5, primary.viewport.center.y, 1e-7)
    }

    @Test
    fun directionalScrollAndDragMeetAtTheSamePoseAndStayWithinCommonLimits() {
        val scroll = pairedCamera()
        val drag = pairedCamera()
        scroll.scroll(Pane.Primary, Offset(40f, 20f))
        drag.gesture(Pane.Secondary, Offset(140f, 75f), Offset(100f, 55f), 1f)
        assertEquals(MapPoint(0.55, 0.55), scroll.viewport.center)
        assertEquals(scroll.viewport, drag.viewport)

        scroll.setPane(Pane.Secondary, smaller, minScale = 2.0, maxScale = 3.0)
        scroll.zoom(10.0)
        assertEquals(2.25, scroll.viewport.scale, 1e-12)
        assertEquals(3.0, assertNotNull(scroll.viewportFor(Pane.Secondary)).scale, 1e-12)
        scroll.scroll(Pane.Primary, Offset(10_000f, -10_000f))
        assertEquals(7.0 / 9.0, scroll.viewport.center.x, 1e-12)
        assertEquals(2.0 / 9.0, scroll.viewport.center.y, 1e-12)
        scroll.zoom(0.01)
        assertEquals(1.5, scroll.viewport.scale, 1e-12)
        assertEquals(2.0, assertNotNull(scroll.viewportFor(Pane.Secondary)).scale, 1e-12)
    }

    @Test
    fun resizePreservesReachableWorldPoseAndRederivesFitRelativeScale() {
        val camera = pairedCamera()
        val pose = MapViewport(MapPoint(0.55, 0.5), 2.0)
        camera.setPose(pose)

        val resized = camera.setPane(Pane.Primary, IntSize(200, 400))

        assertEquals(pose, camera.viewport)
        assertEquals(pose.copy(scale = 4.0), resized.single { it.pane == Pane.Primary }.viewport)
        assertEquals(Offset(200f, 200f), camera.project(Pane.Primary, MapPoint(0.675, 0.5)))
    }

    @Test
    fun replayUsesLogarithmicScaleAndResetRestoresReferencePose() {
        val camera = pairedCamera()
        val from = MapViewport(MapPoint(0.4, 0.4), 2.0)
        val to = MapViewport(MapPoint(0.6, 0.6), 8.0)

        val commands = camera.replay(from, to, 0.5)
        assertEquals(MapPoint(0.5, 0.5), camera.viewport.center)
        assertEquals(4.0, camera.viewport.scale, 1e-12)
        assertEquals(2, commands.size)
        assertTrue(camera.replay(from, to, 0.5).isEmpty())
        camera.replay(from, to, 1.0)
        assertEquals(to, camera.viewport)
        camera.reset()
        assertEquals(MapViewport(scale = 2.0), camera.viewport)
    }

    @Test
    fun sceneReplayConvertsFractionalZoomAboveTheBottomSourceLevel() {
        val camera = pairedCamera()
        camera.replay(MirLabPose(MapPoint(0.5, 0.5), 1.5))

        val expectedWidth = 2 * 256 * 2.0.pow(1.5)
        assertEquals(expectedWidth / reference.width, camera.viewport.scale, 1e-12)
        val landmark = assertNotNull(camera.project(Pane.Primary, MapPoint(0.625, 0.5)))
        assertEquals((200 + expectedWidth / 8).toFloat(), landmark.x, 1e-4f)
    }

    @Test
    fun acknowledgesOnlyLatestCommandsOncePerPaneWithoutChangingThePose() {
        val camera = camera()
        val first = camera.setPane(Pane.Secondary, smaller).first { it.pane == Pane.Primary }
        val latest = camera.zoom(1.5).first { it.pane == Pane.Primary }
        val pose = camera.viewport

        assertFalse(camera.isCurrent(first))
        assertTrue(camera.isCurrent(latest))
        assertFalse(camera.acknowledge(Pane.Primary, first.revision))
        assertTrue(camera.acknowledge(Pane.Primary, latest.revision))
        assertFalse(camera.isCurrent(latest))
        assertFalse(camera.acknowledge(Pane.Primary, latest.revision))
        assertTrue(camera.acknowledge(Pane.Secondary, latest.revision))
        assertEquals(pose, camera.viewport)

        val detached = camera.removePane(Pane.Secondary).single()
        assertEquals(Pane.Primary, detached.pane)
        assertNull(camera.viewportFor(Pane.Secondary))
        assertFalse(camera.acknowledge(Pane.Secondary, detached.revision))
        val remounted = camera.setPane(Pane.Secondary, smaller).first().revision
        assertFalse(camera.acknowledge(Pane.Secondary, latest.revision))
        assertTrue(camera.acknowledge(Pane.Secondary, remounted))
    }

    @Test
    fun incompatiblePaneLimitsAndInvalidInputLeaveCurrentCommandsValid() {
        val camera = camera()
        val command = camera.setPose(MapViewport(scale = 3.0)).single()

        assertTrue(camera.setPane(Pane.Secondary, smaller, minScale = 99.0).isEmpty())
        assertTrue(camera.setPane(Pane.Secondary, IntSize.Zero).isEmpty())
        assertTrue(camera.gesture(Pane.Primary, Offset.Unspecified, Offset.Zero, 1f).isEmpty())
        assertTrue(camera.zoom(Double.NaN).isEmpty())
        assertNull(camera.viewportFor(Pane.Secondary))
        assertTrue(camera.acknowledge(Pane.Primary, command.revision))
        assertEquals(command.viewport, camera.viewport)
    }

    private fun camera() = MirLabCamera(pyramid, reference, initialViewport = MapViewport(scale = 2.0), maxScale = 16.0).also {
        it.setPane(Pane.Primary, reference)
    }

    private fun pairedCamera() = camera().also { it.setPane(Pane.Secondary, smaller) }
}
