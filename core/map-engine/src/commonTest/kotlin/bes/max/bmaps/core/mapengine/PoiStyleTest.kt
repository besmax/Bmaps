/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlin.test.*

class PoiStyleTest {
    @Test fun specificTypesWinAndUnknownTypesStayOptional() {
        assertEquals("cafe", mapPoiIcon("food", "cafe"))
        assertEquals("bicycle_parking", mapPoiIcon("parking", "bicycle_parking"))
        assertEquals("health", mapPoiIcon("healthcare", "unknown"))
        assertEquals("other", mapPoiIcon("waste_basket", null))
        assertEquals("transport", mapPoiCategory("bicycle_parking"))
        assertEquals("outdoors", mapPoiCategory("water"))
        assertEquals("food", mapPoiCategory("cafe"))
    }

    @Test fun defaultExcludesOtherAndPreservesAnExplicitOverrideUntilExit() {
        val lab = RasterMapRenderer()
        lab.setVectorInspection(true)
        assertEquals(setOf("other"), lab.hiddenVectorCategories.value)
        lab.setVectorCategoryVisible("other", true)
        lab.setVectorInspection(true)
        assertTrue(lab.hiddenVectorCategories.value.isEmpty())
        lab.setVectorInspection(false)
        assertTrue(lab.hiddenVectorCategories.value.isEmpty())
    }

    @Test fun cameraZoomFollowsOverzoomAndIgnoresTileReadiness() {
        val camera = MapCameraSnapshot(1, TilePyramid(ZoomRange(14,17)), MapViewport(scale = 2.0),
            MapWindow(0.0,0.0,1.0,1.0), androidx.compose.ui.unit.IntSize(512,512), .125, 8.0)
        assertEquals(15, camera.poiZoom())
        assertEquals(17, camera.copy(viewport = MapViewport(scale = 8.0)).poiZoom())
    }
}
