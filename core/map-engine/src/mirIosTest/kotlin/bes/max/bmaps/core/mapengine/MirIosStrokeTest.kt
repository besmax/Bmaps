/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.overlay.MapStroke
import bes.max.bmaps.core.mapengine.overlay.MapStrokeStyle
import bes.max.bmaps.core.mapengine.render.MirGeometryCache
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.mirHitPath
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class MirIosStrokeTest {
    private val camera = MapCameraSnapshot(1, TilePyramid(ZoomRange(0,0)), MapViewport(rotation = 90.0),
        MapWindow(.0,.0,1.0,1.0), IntSize(100,100), fitScale = 1.0, maxScale = 16.0)
    private val frame = MirGraphicsFrame(100,100,emptyList())
    private val style = MapStrokeStyle(6.0, -65536, -16711936, -16776961, -1)

    @Test fun rotatedDashesPickOnlyPaintedCapsules() {
        val path = MapPath("a", listOf(MapPoint(.1,.5), MapPoint(.9,.5)), Color.Red, dashOffsetPx = .0)
        val route = MapStroke.measured(path, doubleArrayOf(.0,1.0), style)
        val cache = MirGeometryCache()
        val first = cache.render(frame, camera, listOf(route), emptyList())
        assertSame(route, mirHitPath(first, Offset(50f,50f), 12f))
        assertNull(mirHitPath(first, Offset(50f,35f), 12f))
        val moved = route.copy(dashOffsetPx = 10.0)
        val next = cache.render(frame, camera, listOf(moved), emptyList())
        assertSame(moved, mirHitPath(next, Offset(50f,35f), 12f))
        assertSame(first.frame.draws.first().image, next.frame.draws.first().image)
    }
}
