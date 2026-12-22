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
import bes.max.bmaps.core.mapengine.vector.MapVectorPoi
import bes.max.bmaps.core.mapengine.vector.vectorPoiDraws
import bes.max.bmaps.core.mapengine.vector.vectorPoiPages
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class PoiDensityTest {
    private val camera = MapCameraSnapshot(1,TilePyramid(ZoomRange(0,0)),MapViewport(),
        MapWindow(0.0,0.0,1.0,1.0),IntSize(4096,2048),1.0,8.0)

    @Test fun onlyCandidateBudgetLimitsSeparatedIcons() {
        val points = List(2200) { i -> MapVectorPoi("food",MapPoint((i%64+.5)/64,(i/64+.5)/40),1f) }
        val visible = vectorPoiDraws(points,camera,emptyList(),null,32f,vectorPoiPages())
        assertEquals(points.take(2048),visible.map { it.poi })
        assertTrue(visible.last().contains(4064f,1612.8f))
    }

    @Test fun spatialLookupMatchesPaddedRectangleCollisionsAcrossCellBoundaries() {
        val random = kotlin.random.Random(93)
        val points = List(1500) { MapVectorPoi("health",MapPoint(random.nextDouble(),random.nextDouble()),1f) }
        val expected = mutableListOf<MapVectorPoi>()
        for (poi in points) {
            val center = camera.screenPosition(poi.point)
            if (expected.none {
                val offset = camera.screenPosition(it.point) - center
                kotlin.math.abs(offset.x) < 33.5f && kotlin.math.abs(offset.y) < 33.5f
            }) expected.add(poi)
        }
        val visible = vectorPoiDraws(points,camera,emptyList(),null,31.5f,vectorPoiPages())
        assertEquals(expected,visible.map { it.poi })
    }
}
