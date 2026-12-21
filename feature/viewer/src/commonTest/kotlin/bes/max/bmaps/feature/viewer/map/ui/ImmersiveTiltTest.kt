/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import androidx.compose.ui.geometry.Offset
import kotlin.test.*

class ImmersiveTiltTest {
    @Test fun allRequiredFingersMustMoveTogether() {
        val pair = listOf(Offset(0f,60f), Offset(1f,58f))
        val up = pair.map { -it }
        fun matches(enabled: Boolean, motion: List<Offset>) =
            immersiveSwipe(enabled, motion, 48f, 20f) == SwipeDecision.Toggle
        assertTrue(matches(false, pair))
        assertTrue(matches(false, up))
        assertFalse(matches(true, pair))
        assertFalse(matches(false, pair + pair.first()))
        assertTrue(matches(true, pair + pair.first()))
        assertTrue(matches(true, up + up.first()))
        assertFalse(matches(true, pair + Offset.Zero))
        assertFalse(matches(true, pair + Offset(70f,60f)))
        assertFalse(matches(true, pair + Offset(0f,47f)))
    }
}
