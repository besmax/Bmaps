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
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MirLabMotionTest {
    @Test
    fun zoomEasesInLogSpaceAndKeepsBothPanesAtTheSamePose() {
        val camera = camera()
        val motion = LabButtonMotion(camera, camera())
        val request = assertNotNull(motion.zoom(2.0))
        assertEquals(2.0, camera.viewport.scale)

        assertTrue(motion.advance(request, 60_000_000L))
        assertEquals(2.0 * 2.0.pow(0.15625), camera.viewport.scale, 1e-12)
        assertTrue(motion.advance(request, 120_000_000L))
        assertEquals(sqrt(8.0), camera.viewport.scale, 1e-12)
        assertEquals(camera.viewportFor(Pane.Primary), camera.viewportFor(Pane.Secondary))
        assertFalse(motion.advance(request, 240_000_000L))
        assertEquals(MapViewport(scale = 4.0), camera.viewport)
        assertNull(motion.request)
    }

    @Test
    fun rapidZoomRetargetsFromDisplayedPoseAndAccumulatesThePendingTarget() {
        val camera = camera()
        val motion = LabButtonMotion(camera, camera())
        val first = assertNotNull(motion.zoom(2.0))
        motion.advance(first, 120_000_000L)
        val displayed = camera.viewport

        val second = assertNotNull(motion.zoom(2.0))
        assertSame(second, motion.zoom(2.0)) // A held button at the limit cannot restart the tween.
        assertEquals(displayed, camera.viewport)
        assertFalse(motion.advance(first, 240_000_000L))
        motion.advance(second, 120_000_000L)
        assertEquals(sqrt(displayed.scale * 8.0), camera.viewport.scale, 1e-12)
        motion.advance(second, 240_000_000L)
        assertEquals(8.0, camera.viewport.scale)
    }

    @Test
    fun directionalPanEasesAndGestureCancellationDiscardsTheOldTarget() {
        val camera = camera()
        val motion = LabButtonMotion(camera, camera())
        val delta = Offset(40f, 20f)
        val first = assertNotNull(motion.scroll(Pane.Primary, delta))
        motion.advance(first, 60_000_000L)
        assertEquals(0.5078125, camera.viewport.center.x, 1e-12)
        assertEquals(0.5078125, camera.viewport.center.y, 1e-12)
        val second = assertNotNull(motion.scroll(Pane.Secondary, delta))
        motion.advance(second, 240_000_000L)
        assertEquals(0.6, camera.viewport.center.x, 1e-12)
        assertEquals(0.6, camera.viewport.center.y, 1e-12)

        val pending = assertNotNull(motion.scroll(Pane.Primary, delta))
        motion.advance(pending, 120_000_000L)
        motion.cancel()
        camera.gesture(Pane.Secondary, Offset(200f, 100f), Offset(240f, 120f))
        val dragged = camera.viewport
        assertFalse(motion.advance(pending, 240_000_000L))
        assertEquals(dragged, camera.viewport)
        val next = assertNotNull(motion.scroll(Pane.Primary, delta))
        motion.advance(next, 240_000_000L)
        assertEquals(dragged.center.x + 0.05, camera.viewport.center.x, 1e-12)
    }

    @Test
    fun objectPauseFreezesElapsedWhileReplayRunsAndResumesWithoutCatchUp() {
        val initial = LabClocks(MirLabPlayback(100L, selectedId = 4, expandedId = 4), 450L)
        val frozen = initial.advanceSplit(60, replaying = true, animateObjects = true, objectsPaused = true)
        assertEquals(160L, frozen.camera.elapsedMillis)
        assertEquals(450L, frozen.animationMillis)
        assertEquals(4, frozen.camera.expandedId)

        val resumed = frozen.advanceSplit(20, replaying = false, animateObjects = true, objectsPaused = false)
        assertEquals(160L, resumed.camera.elapsedMillis)
        assertTrue(resumed.camera.paused)
        assertEquals(470L, resumed.animationMillis)

        val staticPreset = resumed.advanceSplit(35, replaying = true, animateObjects = false, objectsPaused = false)
        assertEquals(195L, staticPreset.camera.elapsedMillis)
        assertEquals(470L, staticPreset.animationMillis)
    }

    private fun camera(): MirLabCamera {
        val size = IntSize(400, 200)
        val camera = MirLabCamera(TilePyramid(ZoomRange(1, 4), columns = 2), size, MapViewport(scale = 2.0), maxScale = 8.0)
        Pane.entries.forEach { camera.setPane(it, size) }
        return camera
    }
}
