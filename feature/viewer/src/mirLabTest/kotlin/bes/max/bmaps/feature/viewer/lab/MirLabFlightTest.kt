/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class MirLabFlightTest {
    @Test fun stopRejectsLateFrameAndRestartBeginsAtStart() {
        val flight = LabFlight(MapWindow(0.0,0.0,1.0,1.0),2.0)
        val first = assertNotNull(flight.advance(0))
        assertNotEquals(first, flight.advance(5000))
        flight.stop()
        assertNull(flight.advance(100))
        val fresh = LabFlight(MapWindow(0.0,0.0,1.0,1.0),2.0)
        assertEquals(first, fresh.advance(0))
        assertNotNull(fresh.advance(90000))
        assertNull(fresh.advance(1))
    }
}
