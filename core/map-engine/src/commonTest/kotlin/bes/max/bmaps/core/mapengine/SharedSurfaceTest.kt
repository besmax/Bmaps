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
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import androidx.compose.ui.unit.IntSize
import bes.max.mir.ScenePoint
import bes.max.mir.graphics.PerspectiveView
import kotlin.test.*

class SharedSurfaceTest {
    private val region = MapWindow(0.0,0.0,1.0,1.0)
    private val field = FieldTerrain(2000.0, floatArrayOf(0f,0f,0f,0f,100f,0f),
        emptyList(), emptyList(), columns = 3, rows = 2, depthMetres = 1000.0)

    @Test fun rectangularGridWithoutRouteProjectsAnchorAtMeshHeight() {
        assertFalse(field.hasRoute)
        assertEquals(50.0, field.elevation(.5,.5))
        assertEquals(100.0, field.elevation(.5,1.2))
        val camera = MapCameraSnapshot(1, TilePyramid(ZoomRange(1,1), columns = 2),
            MapViewport(), region, IntSize(1000,500), 1.0, 8.0, pitch = 45, terrain = field)
        val expected = PerspectiveView(1000,500,45).project(ScenePoint(500.0,250.0),25.0)!!
        assertEquals(expected.y, camera.screenPosition(MapPoint(.5,.5)).y.toDouble(), .001)
        assertEquals(250f, camera.copy(terrain = null).screenPosition(MapPoint(.5,.5)).y)
    }

    @Test fun rotatedGlyphsStayOutsideDrapedMesh() {
        val image = MirPixels(1,1,byteArrayOf(-1,-1,-1,-1))
        val tile = MirGraphicsQuad(image, floatArrayOf(0f,0f,1000f,0f,1000f,500f,0f,500f),1f)
        val glyph = MirGraphicsQuad(image, floatArrayOf(14f,22f,42f,28f,40f,38f,12f,32f),1f)
        val frame = MirGraphicsFrame(1000,500,listOf(tile,glyph),rasterEnd=1)
        val preview = GraphicsPreview(MapGraphicsMode.Terrain,.5f,.5f,45,region,field)
        preview.bind(frame,region)
        val result = assertNotNull(preview.admit(frame,MirSlotCache()))
        assertContentEquals(intArrayOf(-5,3,45,1000,500,0xff112233.toInt(),1), result.staged.packedGroups().copyOf(7))
    }
}
