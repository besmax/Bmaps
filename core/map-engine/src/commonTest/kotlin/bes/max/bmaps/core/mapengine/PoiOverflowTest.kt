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
import bes.max.bmaps.core.mapengine.vector.PoiCandidates
import bes.max.bmaps.core.mapengine.vector.distributedPois
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class PoiOverflowTest {
    private val camera = MapCameraSnapshot(1,TilePyramid(ZoomRange(0,0)),MapViewport(),
        MapWindow(0.0,0.0,1.0,1.0),IntSize(1200,900),1.0,8.0)
    private val points = List(8192) { i ->
        MapVectorPoi("food",MapPoint((i/64+.5)/128,(i%64+.5)/64),1f)
    }

    private fun select(input: List<MapVectorPoi>): List<MapVectorPoi> {
        val candidates = PoiCandidates()
        input.forEach(candidates::offer)
        return distributedPois(candidates.entries,camera)
    }

    @Test fun denseTilesShareBudgetAndPreserveSelectionWhenOrderChanges() {
        val visible = select(points)
        assertEquals(2048,visible.size)
        assertEquals(visible,select(points.reversed()))
        val cells = visible.groupBy { (it.point.x*8).toInt() to (it.point.y*8).toInt() }
        assertEquals(64,cells.size)
        assertTrue(cells.values.all { it.size >= 8 })
        assertTrue(visible.intersect(select(points.drop(1)).toSet()).size >= 2047)
    }
}
