/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.*
import kotlin.test.*

class SurfaceModesTest {
    @Test fun savedMapsNeverBorrowTheSyntheticRidgeFlightOrCity() {
        val raster = surfaceModes(false, false, false, false)
        assertTrue(MapGraphicsMode.Perspective in raster)
        assertFalse(MapGraphicsMode.Terrain in raster)
        assertFalse(MapGraphicsMode.Flight in raster)
        assertFalse(MapGraphicsMode.City in raster)
        val vector = surfaceModes(false, false, true, false)
        assertTrue(MapGraphicsMode.City in vector)
        assertFalse(MapGraphicsMode.Terrain in vector)
        val dem = surfaceModes(false, true, false, true)
        assertTrue(MapGraphicsMode.Terrain in dem)
        assertTrue(MapGraphicsMode.Flight in dem)
        assertFalse(MapGraphicsMode.City in dem)
        assertEquals(MapGraphicsMode.entries.toList(), surfaceModes(true,false,false,false))
    }
}
