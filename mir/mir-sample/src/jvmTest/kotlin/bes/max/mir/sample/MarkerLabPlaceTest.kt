/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkerLabPlaceTest {
    @Test
    fun oneFocusablePlaceKeepsItsAnchorAndSavedStateThroughEveryPromotion() {
        val place = LabPlace("Beacon")
        val pose = MarkerPose(120f, 90f, 1f, 1f, 0f)
        val symbol = place.display(pose)
        assertEquals(LabForm.Symbol, symbol.form)
        place.next()
        assertEquals(LabForm.Detail, place.display(pose).form)
        place.next()
        place.toggleSaved()
        val card = place.display(pose)
        assertEquals(LabForm.Card, card.form)
        assertTrue(card.saved)
        assertTrue(card.description.contains("Beacon"))
        assertTrue(card.description.contains("saved"))
        assertEquals(symbol.focusId, card.focusId)
        assertEquals(pose, card.pose)
        place.next()
        val moved = place.display(pose.copy(x = 45f))
        assertEquals(LabForm.Symbol, moved.form)
        assertEquals(symbol.focusId, moved.focusId)
        assertEquals(45f, moved.pose.x)
        assertTrue(moved.saved)
    }
}
