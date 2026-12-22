/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.*
import kotlin.test.*

class CityWindowTest {
    private val camera = MapCameraSnapshot(1,TilePyramid(ZoomRange(0,17),tileSize=512),
        MapViewport(MapPoint(.5,.5),65536.0), MapWindow(.49999,.49999,.50001,.50001),
        IntSize(900,900),1.0,65536.0)

    @Test fun projectedCityUsesLocalBoundsAndReusesThemAcrossSmallPans() {
        val area = assertNotNull(camera.cityWindow())
        assertTrue(area.left < camera.visibleWindow.left && area.right > camera.visibleWindow.right)
        assertTrue(area.right-area.left < .001)
        assertEquals(area,camera.copy(viewport = camera.viewport.copy(center = MapPoint(.500001,.5))).cityWindow())
        assertNull(camera.copy(viewport = camera.viewport.copy(rotation = .1)).cityWindow())
    }

    @Test fun localAreaStaysInsideWorldAndHonorsContentBounds() {
        val content = MapWindow(.5,.5,.8,.8)
        val area = camera.copy(pyramid=camera.pyramid.copy(contentBounds=content)).cityWindow()
        assertEquals(.5,assertNotNull(area).left)
        assertEquals(.5,area.top)
    }
}
