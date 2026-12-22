/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class SurfaceRestoreTest {
    @Test fun restoredModesFollowCurrentData() = runTest {
        val map = LabMap(MapConfig(TilePyramid(ZoomRange(0,0))),emptyList(),vector = true,
            prepare = { FieldTerrain(100.0,FloatArray(4),emptyList(),emptyList(),2,2,hasElevation = false) })
        val session = LabSession(map,this)
        assertEquals(MapGraphicsMode.Perspective,session.availableMode(MapGraphicsMode.City))
        session.prepareSurface()
        assertEquals(MapGraphicsMode.Perspective,session.availableMode(MapGraphicsMode.Flight))
        assertEquals(MapGraphicsMode.Perspective,session.availableMode(MapGraphicsMode.Terrain))
        assertEquals(MapGraphicsMode.City,session.availableMode(MapGraphicsMode.City))
    }
}
