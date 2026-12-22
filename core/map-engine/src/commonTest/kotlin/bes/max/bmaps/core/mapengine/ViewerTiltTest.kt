/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.contains
import bes.max.bmaps.core.mapengine.camera.coverageWindow
import bes.max.bmaps.core.mapengine.camera.mapPosition
import bes.max.bmaps.core.mapengine.camera.mirGestureViewport
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.camera.withViewport
import bes.max.bmaps.core.mapengine.diagnostics.GraphicsPreview
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.render.withBackground
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class ViewerTiltTest {
    private val camera = mirCamera(1,0,MapConfig(TilePyramid(ZoomRange(0,6))),
        IntSize(900,600),MapViewport(scale = 16.0, rotation = 35.0)).copy(pitch = 55)

    @Test fun rotatedCornersAndPinchKeepGroundPosition() {
        val window = camera.coverageWindow
        val top = Offset(1f, 1f)
        val point = assertNotNull(camera.mapPosition(top))
        assertTrue(point in window)
        assertTrue(point !in camera.copy(pitch = 0).coverageWindow)
        assertTrue((camera.screenPosition(point)-top).getDistance() < .01f)
        val current = Offset(270f,180f)
        val next = mirGestureViewport(camera,MapInteractions(rotation = true),top,current,1.3f,17f)
        assertTrue((camera.withViewport(next).screenPosition(point)-current).getDistance() < .01f)
    }

    @Test fun stagedOverlaysFollowRetainedRasterDraws() {
        val tile = MirGraphicsQuad(MirPixels(1,1,byteArrayOf(-1,-1,-1,-1)),
            floatArrayOf(120f,80f,520f,80f,520f,400f,120f,400f),1f)
        val frame = MirGraphicsFrame(640,480,listOf(tile,tile),rasterEnd = 1,backdrop = listOf(tile))
            .withBackground(Color.Black)
        val preview = GraphicsPreview(MapGraphicsMode.Perspective,.5f,.5f,55)
        val result = assertNotNull(preview.admit(frame,MirSlotCache()))
        assertContentEquals(intArrayOf(-4,3,55,640,480,0xff000000.toInt(),2),result.staged.packedGroups())
    }
}
