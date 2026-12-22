/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.mapPosition
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapMarkerLayer
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.core.mapengine.render.mirCamera
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class TiltMarkerTest {
    @Test fun upperEdgePinsAreVisibleBeyondFlatBounds() {
        val camera = mirCamera(1, 0, MapConfig(TilePyramid(ZoomRange(0,6))),
            IntSize(900,600), MapViewport(scale = 16.0)).copy(pitch = 55)
        val point = assertNotNull(camera.mapPosition(Offset(450f,25f)))
        val pin = MapMarker("pin", point, "", Color.Green, "", MapMarkerAnchor.CENTER, gpu = true)
        val layer = MapMarkerLayer()
        layer.apply(listOf(pin))
        assertTrue(layer.query(camera.copy(pitch = 0), MapMarkerMode.Hybrid, true).markers.isEmpty())
        assertEquals(listOf(pin), layer.query(camera, MapMarkerMode.Hybrid, true).markers)
    }
}
