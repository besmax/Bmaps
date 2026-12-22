/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.terrain.previewFlightPose
import kotlin.test.*

class FieldFlightTest {
    private val area = MapWindow(0.0,0.0,1.0,1.0)
    private val points = listOf(MapPoint(.25,.25),MapPoint(.5,.5),MapPoint(.75,.75))

    @Test fun flightAndCameraShareGroundProfile() {
        val heights = FloatArray(1369) { (it%37)*10f }
        val scene = FieldTerrain(5000.0, heights, emptyList(), points)
        assertEquals(188.0, scene.route.sample(.5).height)
        val start = previewFlightPose(area, 2.4, 0.0, scene)
        val end = previewFlightPose(area, 2.4, 1.0, scene)
        assertEquals(points.first(), start.center)
        assertEquals(points.last(), end.center)
        assertTrue(end.scale < start.scale)
        assertEquals(start, previewFlightPose(area, 2.4, 0.0, scene))
    }
}
