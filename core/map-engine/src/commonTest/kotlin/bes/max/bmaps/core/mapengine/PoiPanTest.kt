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
import bes.max.bmaps.core.mapengine.vector.distributedPois
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class PoiPanTest {
    private val camera = MapCameraSnapshot(1,TilePyramid(ZoomRange(0,0)),MapViewport(),
        MapWindow(0.0,0.0,1.0,1.0),IntSize(1200,900),1.0,8.0)
    private val points = List(480) { i ->
        MapVectorPoi("food",MapPoint(.1 + i%24*.034,.1 + i/24*.041),1f)
    }

    @Test fun smallPanKeepsEligibleLandmarksInPlace() {
        val moved = camera.copy(visibleWindow = MapWindow(.04,0.0,1.04,1.0))
        val selected = distributedPois(points,camera).take(64)
        assertEquals(selected,distributedPois(points,moved).take(64))
    }

    @Test fun loadedTileOrderCannotReplaceUnrelatedVisibleIcons() {
        val selected = distributedPois(points,camera).take(64)
        assertEquals(selected,distributedPois(points.reversed(),camera).take(64))
        assertTrue(selected.map { (it.point.x*4).toInt() to (it.point.y*4).toInt() }.distinct().size >= 14)
    }
}
