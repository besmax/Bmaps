/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.elevation.PackageElevation
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PackageSurfaceTest {
    private val map = TilePyramid(ZoomRange(10,14), 510,511,4,2)
    private val area = SurfaceExtent(map, MapWindow(.25,.25,.75,.75))

    @Test fun samplesGeographicBoundsWithNoInventedRoute() = runTest {
        val coords = mutableListOf<GeographicCoordinate>()
        val surface = area.sample(emptyList()) {
            coords.add(it)
            PackageElevation.Value(120.0+it.latitude, "datum")
        }
        assertEquals(map.coordinateAt(MapPoint(.25,.25)),coords.first())
        assertEquals(map.coordinateAt(MapPoint(.75,.75)),coords.last())
        assertTrue(coords.size in 6..4225)
        assertTrue(surface.hasElevation)
        assertFalse(surface.hasRoute)
        assertFalse(surface.hasBuildings)
        assertEquals(area.bounds,surface.bounds)
    }

    @Test fun incompleteOrMixedDatumDoesNotBecomeACliff() = runTest {
        assertFalse(area.sample(emptyList()) { PackageElevation.NoData }.hasElevation)
        assertFalse(area.sample(emptyList()) {
            PackageElevation.Value(300.0, if (it.latitude > 0) "north" else "south")
        }.hasElevation)
        assertFailsWith<CancellationException> { area.sample(emptyList()) { throw CancellationException() } }
    }

    @Test fun routeUsesLocalCoordinatesAndNeverBridgesOutsideSpans() {
        val a = requireNotNull(map.coordinateAt(MapPoint(.3,.3)))
        val b = requireNotNull(map.coordinateAt(MapPoint(.7,.7)))
        val out = requireNotNull(map.coordinateAt(MapPoint(.9,.9)))
        val path = area.route(listOf(a,b))
        assertTrue(path.size > 2)
        assertEquals(.1,path.first().x,.00001)
        assertEquals(.9,path.last().y,.00001)
        assertTrue(area.route(listOf(a,out,b)).isEmpty())
    }
}
