/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.*
import kotlin.test.*

class MirLabSelectionTest {
    @Test fun oneOwnerDuringSelectionRetargetAndReturn() {
        val original = MapMarker("7", MapPoint(.2,.3), "pin", androidx.compose.ui.graphics.Color.Red, "", gpu = true)
        val idle = MirLabPlayback()
        val open = idle.select(7)
        val live = original.withSelection(open)
        assertFalse(live.gpu)
        assertEquals("hybrid", live.icon)
        assertEquals(original.position, live.position)
        assertEquals(original.id, live.id)
        assertTrue(original.withSelection(open.select(8)).gpu)
        assertEquals(idle, open.select(7))
    }
}
