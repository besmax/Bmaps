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
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.terrain.TerrainPreview
import bes.max.mir.graphics.PerspectiveView
import kotlin.test.*

class FieldProjectionTest {
    private val scene = FieldTerrain(5000.0, FloatArray(1369) { (it%37)*24f },
        emptyList(), listOf(MapPoint(.2,.3),MapPoint(.4,.5)))

    @Test fun planarLightingReachesBothEdges() {
        val light = scene.light(270)
        assertEquals(light.rgba[4], light.rgba[0])
        assertEquals(light.rgba[4], light.rgba[36*4])
        assertTrue(scene.light(0).rgba.contentEquals(scene.light(360).rgba))
    }

    @Test fun highPeaksStayBelowEyeEvenInShortPanes() {
        val scale = scene.verticalScale(9216.0, 1440)
        assertTrue(864*scale < 1440*.65)
        assertEquals(1.0, scene.verticalScale(5000.0, 2000))
        val frame = MirGraphicsFrame(3000,1440, listOf(MirGraphicsQuad(MirPixels(1,1,byteArrayOf(-1,-1,-1,-1)),
            floatArrayOf(0f,0f,3000f,0f,3000f,1440f,0f,1440f),1f)), rasterEnd = 1)
        for (azimuth in listOf(0,315,360)) {
            val preview = TerrainPreview(MapWindow(0.0,0.0,1.0,1.0), MapWindow(.3,.4,.6255208333333333,.55625),
                PerspectiveView(3000,1440,55), scene, scene.light(azimuth))
            val terrain = assertNotNull(preview.surface(frame))
            assertNotNull(preview.flight(terrain))
        }
    }
}
