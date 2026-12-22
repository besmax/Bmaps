/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.diagnostics.GraphicsPreview
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.terrain.TerrainFace
import bes.max.bmaps.core.mapengine.terrain.TerrainVertex
import bes.max.bmaps.core.mapengine.vector.MapVectorPoi
import bes.max.bmaps.core.mapengine.vector.distributedPois
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class CityFrameTest {
    private val extent = MapWindow(0.0,0.0,1.0,1.0)
    private val field = FieldTerrain(2000.0,FloatArray(4), emptyList(), emptyList(),2,2)
    private val camera = MapCameraSnapshot(1,TilePyramid(ZoomRange(0,0)),MapViewport(),extent,IntSize(800,800),1.0,8.0)

    @Test fun changingBuildingBatchIsBoundToOneFrameOnly() {
        val frame = MirGraphicsFrame(800,800,listOf(MirGraphicsQuad(MirPixels(1,1,byteArrayOf(-1,-1,-1,-1)),
            floatArrayOf(0f,0f,800f,0f,800f,800f,0f,800f),1f)), rasterEnd = 1)
        val preview = GraphicsPreview(MapGraphicsMode.City,.5f,.5f,42,extent,field)
        val roof = TerrainFace(TerrainVertex(MapPoint(.4,.4),15.0), TerrainVertex(MapPoint(.5,.4),15.0),
            TerrainVertex(MapPoint(.5,.5),15.0),-1)
        preview.bind(frame,extent,listOf(roof))
        val first = assertNotNull(preview.admit(frame,MirSlotCache()))
        val second = frame.copy()
        preview.bind(second,extent)
        assertNull(preview.admit(frame,MirSlotCache()))
        val next = assertNotNull(preview.admit(second,MirSlotCache()))
        assertEquals(21,first.staged.packedGroups().size-next.staged.packedGroups().size)
    }

    @Test fun poiBudgetSamplesAcrossScreenBeforeFillingDenseCorner() {
        val dense = List(80) { MapVectorPoi("other",MapPoint(.05,.05+it*.0001),1f) }
        val distant = MapVectorPoi("food",MapPoint(.85,.85),1f)
        assertTrue(distant in distributedPois(dense+distant,camera).take(2))
    }
}
