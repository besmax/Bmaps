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

class FieldTerrainTest {
    @Test fun heightsFollowMeshDiagonalAndAreCopied() {
        val heights = FloatArray(1369)
        heights[38] = 100f
        val scene = FieldTerrain(5000.0, heights, emptyList(), listOf(MapPoint(.2,.3), MapPoint(.3,.4)))
        heights.fill(0f)
        assertEquals(50.0, scene.elevation(.5/36,.5/36))
        assertEquals(25.0, scene.elevation(.25/36,.75/36))
        assertEquals(0.0, scene.elevation(1.0,1.0))
        assertFalse(scene.light(90).rgba.contentEquals(scene.light(270).rgba))
    }

    @Test fun rejectInvalidHeights() {
        assertFailsWith<IllegalArgumentException> {
            FieldTerrain(5000.0, FloatArray(1369) { Float.NaN }, emptyList(), listOf(MapPoint(.2,.3), MapPoint(.3,.4)))
        }
    }
}
