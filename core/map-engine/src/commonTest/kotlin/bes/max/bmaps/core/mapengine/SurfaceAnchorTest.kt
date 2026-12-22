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
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.render.MirGeometryCache
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class SurfaceAnchorTest {
    @Test fun markerAndLabelShareElevatedAnchor() {
        val camera = MapCameraSnapshot(1,TilePyramid(ZoomRange(0,0)),MapViewport(),MapWindow(0.0,0.0,1.0,1.0),
            IntSize(800,800),1.0,8.0,pitch = 45,
            terrain = FieldTerrain(800.0,FloatArray(4) { 100f }, emptyList(),emptyList(),2,2))
        val marker = MapMarker("pin",MapPoint(.5,.5),"pin",Color.Red,"",MapMarkerAnchor.CENTER,gpu = true)
        val frame = MirGeometryCache().render(MirGraphicsFrame(800,800,emptyList()),camera,emptyList(),listOf(marker))
        val p = frame.frame.draws.single().xy
        assertEquals(camera.screenPosition(marker.position).y,(p[1]+p[5])/2,.01f)
    }
}
