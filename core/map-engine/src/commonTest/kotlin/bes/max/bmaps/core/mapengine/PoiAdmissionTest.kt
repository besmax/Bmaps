/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.render.*
import bes.max.bmaps.core.mapengine.vector.*
import kotlin.test.*

class PoiAdmissionTest {
    private val camera = MapCameraSnapshot(1, TilePyramid(ZoomRange(16, 16)), MapViewport(),
        MapWindow(0.0, 0.0, 1.0, 1.0), IntSize(2048, 2048), 1.0, 4.0)

    @Test fun aDenseClusterLeavesSpaceForAnIsolatedLandmark() {
        for (size in listOf(2048, 16383, 16384)) {
            val cloud = List(size) { MapVectorPoi("food", MapPoint(.0625 + it * 1e-7, .0625), 1f) }
            val landmark = MapVectorPoi("other", MapPoint(.114, .0625), 1f)
            val points = cloud + landmark
            val grid = camera.poiGrid()
            for (input in listOf(points, points.reversed())) {
                val ordered = preparePois(grid) { add -> input.forEach(add) } ?: run {
                    val sample = PoiCandidates(grid)
                    input.forEach(sample::offer)
                    grid.order(sample.entries)
                }
                val accepted = vectorPoiDraws(ordered, camera, emptyList(), null, 16f, vectorPoiPages())
                assertEquals(2, accepted.size)
                assertSame(landmark, accepted.last().poi)
            }
        }
    }

    @Test fun anExtraIconPageCannotEvictAnEntireShapedLabel() {
        fun quad() = MirGraphicsQuad(MirPixels(1, 1, ByteArray(4)), FloatArray(8), 1f)
        val frame = MirOverlayFrame(MirGraphicsFrame(100, 100, List(63) { quad() }), emptyList(), emptyList())
        val first = quad()
        val second = first.copy(xy = FloatArray(8))
        val icon = quad()
        val result = frame.insertSymbols(63, listOf(first, second), listOf(icon, first))
        assertEquals(listOf(first, second, first), result.frame.draws.drop(63))
    }
}
