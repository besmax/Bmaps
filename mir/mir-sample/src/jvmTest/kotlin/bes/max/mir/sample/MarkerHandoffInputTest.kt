/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkerHandoffInputTest {
    @Test
    fun settlementPreservesPressUntilOwnershipChanges() {
        for (key in listOf(Key.Spacebar, Key.Enter)) {
            val state = MarkerHandoffState(1)
            val input = MarkerHandoffInput(state)
            val actions = mutableListOf<Long>()
            state.select(31, MarkerHandoffFrame(1, 1, true), settled = false)
            val down = state.selection!!
            input.key(down, key, KeyEventType.KeyDown, actions::add)
            state.sample(31, MarkerHandoffFrame(1, 2, true), settled = true)
            input.key(state.selection!!, key, KeyEventType.KeyUp, actions::add)
            assertEquals(listOf(31L), actions)
            assertTrue(state.activate(down, MarkerHandoffOwner.Gpu, actions::add))
            state.panelPlaced(state.selection!!.target, true)
            assertFalse(state.activate(down, MarkerHandoffOwner.Gpu, actions::add))
        }
    }

    private val state = MarkerHandoffState(1)
    private val input = MarkerHandoffInput(state)
    private val activated = mutableListOf<Long>()

    @Test
    fun keyRepeatDoesNotRepeatActivationAndTabStaysAvailableToFocusTraversal() {
        state.select(31, MarkerHandoffFrame(1, 1, true), settled = true)
        val preview = state.selection!!
        assertFalse(input.key(preview, Key.Tab, KeyEventType.KeyDown, activated::add))
        for (key in listOf(Key.Enter, Key.Spacebar, Key.NumPadEnter, Key.DirectionCenter)) {
            repeat(3) { assertTrue(input.key(preview, key, KeyEventType.KeyDown, activated::add)) }
            assertTrue(input.key(preview, key, KeyEventType.KeyUp, activated::add))
        }
        assertEquals(List(4) { 31L }, activated)
    }

    @Test
    fun keyUpCannotTransferBetweenOwnersOrSurviveFocusLoss() {
        state.select(31, MarkerHandoffFrame(1, 1, true), settled = true)
        val preview = state.selection!!
        input.key(preview, Key.Enter, KeyEventType.KeyDown, activated::add)
        state.panelPlaced(preview.target, true)
        val panel = state.selection!!
        input.key(panel, Key.Enter, KeyEventType.KeyUp, activated::add)
        input.key(preview, Key.Enter, KeyEventType.KeyUp, activated::add)
        input.key(panel, Key.Enter, KeyEventType.KeyDown, activated::add)
        input.focusLost()
        input.key(panel, Key.Enter, KeyEventType.KeyUp, activated::add)
        assertTrue(activated.isEmpty())
        input.key(panel, Key.Enter, KeyEventType.KeyDown, activated::add)
        input.key(panel, Key.Enter, KeyEventType.KeyUp, activated::add)
        assertEquals(listOf(31L), activated)
    }
}
