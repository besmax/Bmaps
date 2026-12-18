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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkerLabPinTest {
    @Test
    fun showThenInterruptMoveFromTheDisplayedPose() {
        val pin = LabPin(60f, 90f)
        assertFalse(pin.pose.hitTest(60f, 80f, 40f, 50f))
        pin.show(true)
        pin.sample(200)
        assertEquals(0.5f, pin.pose.opacity)
        assertEquals(60f, pin.pose.x)
        val visible = pin.pose
        pin.move(160f, 190f)
        pin.sample(0)
        assertEquals(visible, pin.pose)
        pin.sample(200)
        assertEquals(110f, pin.pose.x)
        assertEquals(140f, pin.pose.y)
        assertTrue(pin.pose.hitTest(110f, 136f, 40f, 50f))
        pin.show(false)
        pin.sample(400)
        assertEquals(0f, pin.pose.opacity)
        assertEquals(110f, pin.pose.x)
        assertEquals(140f, pin.pose.y)
    }
}
