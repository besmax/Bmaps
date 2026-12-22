/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import kotlin.test.*

class FieldRibbonTest {
    @Test fun uphillSideClearsGroundAtLowZoom() {
        val scene = FieldTerrain(3600.0, FloatArray(1369) { (it%37)*50f }, emptyList(),
            listOf(MapPoint(.3,.4),MapPoint(.4,.5)))
        assertTrue(scene.ribbonBias(360.0, .1) + 8*.1 > 6*.5)
        assertEquals(0.0, scene.ribbonBias(3600.0, 1.0))
    }
}
