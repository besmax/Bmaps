/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.CameraCommand
import bes.max.bmaps.core.mapengine.camera.CameraMoveOutcome
import bes.max.bmaps.core.mapengine.camera.CameraMoveResult
import bes.max.bmaps.core.mapengine.camera.MapController
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.core.mapengine.integration.seekDestination

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.cameraDestination
import bes.max.bmaps.core.mapengine.render.dispatchMapHold
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class CameraControllerTest {
    private val camera = MapCameraSnapshot(7, TilePyramid(ZoomRange(0, 5)), MapViewport(),
        MapWindow(0.0, 0.0, 1.0, 1.0), IntSize(1024, 1024), 0.125, 32.0)

    @Test fun catchingElasticMotionKeepsTheDisplayedPoseUntilExplicitCancellation() = runTest {
        val renderer = MapRenderer()
        val interactions = MapInteractions(cameraBounds = MapCameraBounds.CenterInside, elasticOverscroll = true)
        renderer.setContent(7, MapConfig(camera.pyramid, interactions = interactions), emptyList())
        renderer.resize(camera.layout)
        val job = launch { renderer.runMir() }
        try {
            runCurrent()
            val scene = assertNotNull(renderer.state.value.mir)
            val outside = MapViewport(MapPoint(-.05, .5))
            scene.move(outside)
            renderer.controller.beginGesture()
            runCurrent()
            val caught = assertNotNull(renderer.state.value.mir).camera
            assertEquals(outside, caught.viewport)
            assertEquals(MapPoint(0.0, .5), renderer.camera.value?.viewport?.center)
            var held: MapPoint? = null
            dispatchMapHold(caught, androidx.compose.ui.geometry.Offset(768f, 512f)) { held = it }
            assertEquals(.2, assertNotNull(held).x, 1e-10)
            renderer.controller.cancelMove()
            runCurrent()
            assertEquals(renderer.camera.value, renderer.state.value.mir?.camera)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test fun cameraCommandsClampRelativeScaleAndRejectInvalidDestinations() {
        val point = MapPoint(0.2, 0.7)
        assertEquals(MapViewport(point, 32.0), cameraDestination(camera, MapViewport(point, 90.0)))
        assertEquals(MapViewport(point, 1.0), cameraDestination(camera, MapViewport(point, 0.5)))
        assertNull(cameraDestination(camera, MapViewport(point, Double.NaN)))
        assertNull(cameraDestination(camera, MapViewport(MapPoint(-1.0, 0.5), 2.0)))
        assertNull(cameraDestination(camera.copy(zoomEnabled = false), MapViewport(point, 2.0)))
    }

    @Test fun replacingQueuedMoveReportsCancellationAndOnlyLatestMoveCompletes() = runTest {
        val controller = MapController()
        controller.moveTo(7, 1, MapViewport(scale = 2.0))
        controller.moveTo(7, 2, MapViewport(scale = 8.0))
        assertEquals(CameraMoveResult(1, 7, CameraMoveOutcome.CANCELLED, null), controller.results.first())
        val command = controller.commands.first()
        assertTrue(controller.isCurrent(command))
        controller.finish(command, CameraMoveOutcome.COMPLETED, camera)
        assertEquals(CameraMoveResult(2, 7, CameraMoveOutcome.COMPLETED, camera), controller.results.first())
        assertFalse(controller.isCurrent(command))
    }

    @Test fun gestureAndRelativeZoomCancelPendingAbsoluteMove() = runTest {
        val controller = MapController()
        controller.moveTo(7, 1, MapViewport(scale = 2.0))
        controller.cancelMove()
        assertEquals(CameraMoveOutcome.CANCELLED, controller.results.first().outcome)
        controller.moveTo(7, 2, MapViewport(scale = 2.0))
        controller.zoomIn()
        assertEquals(2L, controller.results.first().requestId)
        assertTrue(controller.commands.first() is CameraCommand.Zoom)
    }

    @Test fun engineRetirementCancelsItsPendingMove() = runTest {
        val controller = MapController()
        controller.moveTo(7, 42, MapViewport(scale = 2.0))
        controller.retire(7)
        assertEquals(CameraMoveResult(42, 7, CameraMoveOutcome.CANCELLED, null), controller.results.first())
    }

    @Test fun rapidSeeksAreDeliveredInOrderWithoutMoveResults() = runTest {
        val controller = MapController()
        val poses = List(3) { MapViewport(MapPoint(0.25 + it * 0.125, 0.5), 2.0) }
        poses.forEach { controller.seek(camera.session, it) }

        val delivered = mutableListOf<MapViewport>()
        controller.commands.take(poses.size).collect { command ->
            val seek = assertIs<CameraCommand.Seek>(command)
            assertTrue(controller.isCurrent(seek))
            assertEquals(camera.session, seek.session)
            delivered += seek.viewport
            controller.finish(seek, CameraMoveOutcome.COMPLETED, camera)
        }
        assertEquals(poses, delivered)
        val result = async { controller.results.first() }
        runCurrent()
        assertFalse(result.isCompleted)
        result.cancelAndJoin()
    }

    @Test fun seekCancelsAnAnimatedMoveAndRetirementDropsQueuedSeeks() = runTest {
        val controller = MapController()
        controller.moveTo(camera.session, 42, MapViewport(scale = 2.0))
        controller.seek(camera.session, MapViewport(scale = 3.0))
        assertEquals(CameraMoveResult(42, camera.session, CameraMoveOutcome.CANCELLED, null), controller.results.first())

        controller.retire(camera.session)
        assertIs<CameraCommand.Cancel>(controller.commands.first())
    }

    @Test fun seekDestinationValidatesTheSessionAndClampsEvenWithGesturesDisabled() {
        val locked = camera.copy(zoomEnabled = false)
        val target = MapViewport(MapPoint(0.25, 0.75), 64.0)
        assertEquals(target.copy(scale = 32.0), seekDestination(locked, locked.session, target))
        assertNull(seekDestination(locked, locked.session - 1, target))
        assertNull(seekDestination(locked, locked.session, target.copy(scale = Double.NaN)))
        assertNull(seekDestination(locked, locked.session, target.copy(center = MapPoint(1.1, 0.5))))
        assertNull(cameraDestination(locked, target))
    }

    @Test fun mirUpdatesTheLatestValidSeekWithoutEmittingViewportFeedback() = runTest {
        val renderer = MapRenderer()
        val config = MapConfig(camera.pyramid, maxScale = 4.0, interactions = MapInteractions(false, false))
        renderer.setContent(7, config, emptyList())
        renderer.resize(camera.layout)
        val job = launch { renderer.runMir() }
        try {
            val initial = assertIs<MapEvent.ViewportChanged>(renderer.events.first().event)
            assertEquals(config.initialViewport, initial.viewport)
            val session = assertNotNull(renderer.camera.value).session
            val target = MapViewport(MapPoint(0.625, 0.375), 3.0)
            val unexpectedEvent = async { renderer.events.first() }
            try {
                renderer.controller.seek(session, MapViewport(MapPoint(0.4, 0.6), 2.0))
                renderer.controller.seek(session, target)
                renderer.controller.seek(session - 1, MapViewport())
                runCurrent()
                assertEquals(target, renderer.camera.value?.viewport)
                assertEquals(target, renderer.state.value.mir?.camera?.viewport)
                assertFalse(unexpectedEvent.isCompleted)
            } finally {
                unexpectedEvent.cancelAndJoin()
            }
        } finally {
            job.cancelAndJoin()
        }
    }
}
