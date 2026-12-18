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

internal class MarkerHandoffInput(private val state: MarkerHandoffState) {
    private var pressed: MarkerHandoffSelection? = null
    private var pressedKey: Key? = null

    fun key(
        selection: MarkerHandoffSelection,
        key: Key,
        type: KeyEventType,
        action: (Long) -> Unit,
    ): Boolean {
        when (key) {
            Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar -> Unit
            else -> return false
        }
        when (type) {
            KeyEventType.KeyDown -> if (pressed == null) {
                pressed = selection
                pressedKey = key
            }
            KeyEventType.KeyUp -> if (pressedKey == key) {
                val matches = pressed?.ownership === selection.ownership
                focusLost()
                if (matches) state.activate(selection, selection.owner, action)
            }
            else -> return false
        }
        return true
    }

    fun focusLost() {
        pressedKey = null
        pressed = null
    }
}
