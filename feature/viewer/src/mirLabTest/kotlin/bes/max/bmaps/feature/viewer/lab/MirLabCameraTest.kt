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
        val commands = camera.setPane(Pane.MapCompose, smaller)

        assertEquals(setOf(Pane.Mir, Pane.MapCompose), commands.map { it.pane }.toSet())
        assertEquals(1, commands.map { it.revision }.distinct().size)
        assertEquals(2.0, assertNotNull(camera.viewportFor(Pane.Mir)).scale, 1e-12)
        assertEquals(8.0 / 3.0, assertNotNull(camera.viewportFor(Pane.MapCompose)).scale, 1e-12)
        val landmark = MapPoint(0.625, 0.625)
        assertEquals(Offset(300f, 150f), camera.project(Pane.Mir, landmark))
        assertEquals(Offset(250f, 125f), camera.project(Pane.MapCompose, landmark))
    }

    @Test
    fun offCenterPinchAndReversalFromEitherPaneKeepTheSameWorldFocalPoint() {
        val mir = pairedCamera()
        val legacy = pairedCamera()
        val mirStart = Offset(280f, 70f)
        val mirEnd = Offset(242f, 82f)
        val paneOffset = Offset(50f, 25f)
        val focal = MapPoint(0.6, 0.425)

        mir.gesture(Pane.Mir, mirStart, mirEnd, 1.5f)
        legacy.gesture(Pane.MapCompose, mirStart - paneOffset, mirEnd - paneOffset, 1.5f)

        assertEquals(mir.viewport, legacy.viewport)
        assertEquals(3.0, mir.viewport.scale, 1e-12)
        assertEquals(0.565, mir.viewport.center.x, 1e-12)
        assertEquals(0.455, mir.viewport.center.y, 1e-12)
        assertEquals(mirEnd, mir.project(Pane.Mir, focal))
        assertEquals(mirEnd - paneOffset, mir.project(Pane.MapCompose, focal))

        mir.gesture(Pane.MapCompose, mirEnd - paneOffset, mirStart - paneOffset, 2f / 3f)
        assertEquals(2.0, mir.viewport.scale, 1e-6)
        assertEquals(0.5, mir.viewport.center.x, 1e-7)
        assertEquals(0.5, mir.viewport.center.y, 1e-7)
    }

    @Test
    fun directionalScrollAndDragMeetAtTheSamePoseAndStayWithinCommonLimits() {
        val scroll = pairedCamera()
        val drag = pairedCamera()
        scroll.scroll(Pane.Mir, Offset(40f, 20f))
        drag.gesture(Pane.MapCompose, Offset(140f, 75f), Offset(100f, 55f), 1f)
        assertEquals(MapPoint(0.55, 0.55), scroll.viewport.center)
        assertEquals(scroll.viewport, drag.viewport)

        scroll.setPane(Pane.MapCompose, smaller, minScale = 2.0, maxScale = 3.0)
        scroll.zoom(10.0)
        assertEquals(2.25, scroll.viewport.scale, 1e-12)
        assertEquals(3.0, assertNotNull(scroll.viewportFor(Pane.MapCompose)).scale, 1e-12)
        scroll.scroll(Pane.Mir, Offset(10_000f, -10_000f))
        assertEquals(7.0 / 9.0, scroll.viewport.center.x, 1e-12)
        assertEquals(2.0 / 9.0, scroll.viewport.center.y, 1e-12)
        scroll.zoom(0.01)
        assertEquals(1.5, scroll.viewport.scale, 1e-12)
        assertEquals(2.0, assertNotNull(scroll.viewportFor(Pane.MapCompose)).scale, 1e-12)
    }

    @Test
    fun resizePreservesReachableWorldPoseAndRederivesFitRelativeScale() {
        val camera = pairedCamera()
        val pose = MapViewport(MapPoint(0.55, 0.5), 2.0)
        camera.setPose(pose)

        val resized = camera.setPane(Pane.Mir, IntSize(200, 400))

        assertEquals(pose, camera.viewport)
        assertEquals(pose.copy(scale = 4.0), resized.single { it.pane == Pane.Mir }.viewport)
        assertEquals(Offset(200f, 200f), camera.project(Pane.Mir, MapPoint(0.675, 0.5)))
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
        val landmark = assertNotNull(camera.project(Pane.Mir, MapPoint(0.625, 0.5)))
        assertEquals((200 + expectedWidth / 8).toFloat(), landmark.x, 1e-4f)
    }

    @Test
    fun acknowledgesOnlyLatestCommandsOncePerPaneWithoutChangingThePose() {
        val camera = camera()
        val first = camera.setPane(Pane.MapCompose, smaller).first { it.pane == Pane.Mir }
        val latest = camera.zoom(1.5).first { it.pane == Pane.Mir }
        val pose = camera.viewport

        assertFalse(camera.isCurrent(first))
        assertTrue(camera.isCurrent(latest))
        assertFalse(camera.acknowledge(Pane.Mir, first.revision))
        assertTrue(camera.acknowledge(Pane.Mir, latest.revision))
        assertFalse(camera.isCurrent(latest))
        assertFalse(camera.acknowledge(Pane.Mir, latest.revision))
        assertTrue(camera.acknowledge(Pane.MapCompose, latest.revision))
        assertEquals(pose, camera.viewport)

        val detached = camera.removePane(Pane.MapCompose).single()
        assertEquals(Pane.Mir, detached.pane)
        assertNull(camera.viewportFor(Pane.MapCompose))
        assertFalse(camera.acknowledge(Pane.MapCompose, detached.revision))
        val remounted = camera.setPane(Pane.MapCompose, smaller).first().revision
        assertFalse(camera.acknowledge(Pane.MapCompose, latest.revision))
        assertTrue(camera.acknowledge(Pane.MapCompose, remounted))
    }

    @Test
    fun incompatiblePaneLimitsAndInvalidInputLeaveCurrentCommandsValid() {
        val camera = camera()
        val command = camera.setPose(MapViewport(scale = 3.0)).single()

        assertTrue(camera.setPane(Pane.MapCompose, smaller, minScale = 99.0).isEmpty())
        assertTrue(camera.setPane(Pane.MapCompose, IntSize.Zero).isEmpty())
        assertTrue(camera.gesture(Pane.Mir, Offset.Unspecified, Offset.Zero, 1f).isEmpty())
        assertTrue(camera.zoom(Double.NaN).isEmpty())
        assertNull(camera.viewportFor(Pane.MapCompose))
        assertTrue(camera.acknowledge(Pane.Mir, command.revision))
        assertEquals(command.viewport, camera.viewport)
    }

    private fun camera() = MirLabCamera(pyramid, reference, initialViewport = MapViewport(scale = 2.0), maxScale = 16.0).also {
        it.setPane(Pane.Mir, reference)
    }

    private fun pairedCamera() = camera().also { it.setPane(Pane.MapCompose, smaller) }
}
