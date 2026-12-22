/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.vector.MapVectorPoi
import bes.max.bmaps.core.mapengine.vector.poiGrid
import bes.max.bmaps.core.mapengine.vector.preparePois
import bes.max.bmaps.core.mapengine.vector.vectorPoiDraws
import bes.max.bmaps.core.mapengine.vector.vectorPoiPages
import androidx.compose.ui.unit.IntSize
import kotlin.test.*
class PoiPlanTest {
    private val camera = MapCameraSnapshot(1,TilePyramid(ZoomRange(0,0)),MapViewport(),
        MapWindow(0.0,0.0,.5,.5),IntSize(1200,900),1.0,8.0)

    @Test fun onlyZoomTierChangesSpatialOrderAndClippingUsesLiveCamera() {
        val moved = camera.copy(visibleWindow = MapWindow(.5,0.0,1.0,.5))
        val grid = camera.poiGrid()
        assertEquals(grid,moved.poiGrid())
        assertNotEquals(grid,camera.copy(visibleWindow = MapWindow(0.0,0.0,.25,.25)).poiGrid())
        val west = MapVectorPoi("food",MapPoint(.25,.25),1f)
        val east = MapVectorPoi("shopping",MapPoint(.75,.25),1f)
        val prepared = assertNotNull(preparePois(grid) { add -> repeat(2500) { add(west) }; add(east) })
        fun visible(view: MapCameraSnapshot) = vectorPoiDraws(prepared,view,emptyList(),null,18f,vectorPoiPages())
        assertEquals(west,visible(camera).single().poi)
        assertEquals(east,visible(moved).single().poi)
    }

    @Test fun excessiveInputFallsBackWithoutKeepingPartialCandidates() {
        val poi = MapVectorPoi("food",MapPoint(.25,.25),1f)
        assertNull(preparePois(camera.poiGrid()) { add -> repeat(100000) { add(poi) } })
    }
}
