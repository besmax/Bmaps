/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.diagnostics.GraphicsPreview
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.diagnostics.overlayCamera
import bes.max.bmaps.core.mapengine.diagnostics.tilePixel
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import androidx.compose.ui.unit.IntSize
import bes.max.mir.ScenePoint
import bes.max.mir.graphics.PerspectiveView
import kotlin.test.*

class SurfacePickingTest {
    private val extent = MapWindow(0.0,0.0,1.0,1.0)
    private val camera = MapCameraSnapshot(1,TilePyramid(ZoomRange(0,0)),MapViewport(),
        extent,IntSize(800,800),1.0,8.0)
    private val field = FieldTerrain(2000.0,FloatArray(4) { 80f },emptyList(),emptyList(),2,2)
    private val page = MirGraphicsQuad(MirPixels(1,1,byteArrayOf(-1,-1,-1,-1)),
        floatArrayOf(0f,0f,800f,0f,800f,800f,0f,800f),1f)

    @Test fun tiltedIconAndUnderlyingFeatureUseTheSameSubmittedSurface() {
        val frame = MirGraphicsFrame(800,800,listOf(page),rasterEnd = 1)
        val preview = GraphicsPreview(MapGraphicsMode.Terrain,.5f,.5f,55,extent,field)
        val bound = preview.bind(frame,extent)
        val handle = assertNotNull(bound.admit(frame,MirSlotCache())?.handle)
        val projected = camera.overlayCamera(preview)
        val anchor = projected.screenPosition(MapPoint(.65,.25))
        val expected = assertNotNull(PerspectiveView(800,800,55).project(ScenePoint(520.0,200.0),32.0))
        assertEquals(expected.y,anchor.y.toDouble(),.001)
        val point = assertNotNull(handle.tilePixel(anchor))
        assertEquals(520.0,point.x,.001)
        assertEquals(200.0,point.y,.001)
        assertNull(handle.tilePixel(androidx.compose.ui.geometry.Offset(1f,1f)))
    }

    @Test fun labPerspectiveAlsoProjectsLabelsAndLeavesOrdinaryCameraAlone() {
        val preview = GraphicsPreview(MapGraphicsMode.Perspective,.5f,.5f,42)
        assertEquals(42,camera.overlayCamera(preview).pitch)
        assertSame(camera,camera.overlayCamera(null))
    }
}
