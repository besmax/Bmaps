/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapPoint
import kotlin.test.*

class MirLabGradientTest {
    @Test fun optInLeavesBenchmarkAndEditingAlone() {
        val track = LabOptions().choose(MirLabPreset.TRACK)
        assertFalse(track.useGradient())
        val colored = track.copy(gradient = true)
        assertTrue(colored.useGradient())
        assertFalse(colored.choose(MirLabPreset.EDITING).useGradient())
    }

    @Test fun routeSamplesUseDistanceAndPreservePointCount() {
        val values = labRouteValues(listOf(MapPoint(.0, .0), MapPoint(.25, .0), MapPoint(.25, .0), MapPoint(.25, .75)))
        assertContentEquals(doubleArrayOf(0.0, .25, .25, 1.0), values)
        assertContentEquals(doubleArrayOf(0.0, 0.0), labRouteValues(List(2) { MapPoint(.5, .5) }))
    }
}
