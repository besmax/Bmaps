/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.vector.poiLayerZoom
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class PoiZoomTest {
    private val camera = MapCameraSnapshot(
        1, TilePyramid(ZoomRange(14, 17)), MapViewport(), MapWindow(0.0, 0.0, 1.0, 1.0),
        IntSize(512, 512), fitScale = .125, maxScale = 16.0,
    )

    @Test fun overviewSkipsTheWholeLayerEvenWhenOtherIsEnabled() {
        for (scale in listOf(1.0, 2.0, 3.999)) {
            val view = camera.copy(viewport = MapViewport(scale = scale))
            assertNull(view.poiLayerZoom())
        }
    }

    @Test fun streetDetailUsesCameraZoomAcrossTiltAndOverzoom() {
        val street = camera.copy(viewport = MapViewport(scale = 4.0))
        assertEquals(16, street.poiLayerZoom())
        assertEquals(16, street.copy(pitch = 55).poiLayerZoom())
        assertEquals(17, street.copy(viewport = MapViewport(scale = 8.0)).poiLayerZoom())
        assertNull(street.copy(layout = IntSize.Zero).poiLayerZoom())
    }
}
