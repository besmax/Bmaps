/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation

import bes.max.bmaps.core.mapengine.GeographicCoordinate
import kotlin.test.*

class OnlineLocationFocusTest {
    private val point = GeographicCoordinate(55.0, 37.0)
    private val moves = mutableListOf<Int?>()
    private var ready = false
    private val focus = OnlineLocationFocus { _, zoom ->
        if (ready) moves.add(zoom)
        ready
    }

    @Test
    fun replacingPendingFirstRequestKeepsInitialZoomAndUsesLatestFix() {
        val latest = GeographicCoordinate(56.0, 38.0)
        val accepted = mutableListOf<Pair<GeographicCoordinate, Int?>>()
        val pending = OnlineLocationFocus { coordinate, zoom ->
            if (ready) accepted.add(coordinate to zoom)
            ready
        }
        pending.request(point)
        pending.request(latest)
        ready = true
        pending.cameraReady()
        assertEquals(latest to 13, accepted.single())
    }

    @Test
    fun firstExplicitRequestWaitsForCameraAndLaterMovesPreserveZoom() {
        focus.request(point)
        ready = true
        focus.cameraReady()
        focus.cameraReady()
        focus.initial(point, 5.0)
        focus.request(point)
        assertEquals(listOf(13, null), moves)
    }

    @Test
    fun gestureDropsPendingRequestAndDisablesAutoFocus() {
        focus.request(point)
        focus.interacted()
        ready = true
        focus.cameraReady()
        focus.initial(point, 5.0)
        assertTrue(moves.isEmpty())
        focus.request(point)
        assertNull(moves.single())
    }

    @Test
    fun invalidAccuracyAndUnavailableCameraDoNotConsumeInitialFocus() {
        focus.initial(point, 5.0)
        ready = true
        focus.initial(point, Double.NaN)
        focus.initial(point, -1.0)
        assertTrue(moves.isEmpty())
        focus.initial(point, 500.0)
        focus.initial(point, 10.0)
        assertEquals(13, moves.single())
    }
}
