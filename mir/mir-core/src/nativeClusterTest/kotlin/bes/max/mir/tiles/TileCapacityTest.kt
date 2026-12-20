/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import kotlin.test.*

class TileCapacityTest {
    @Test fun activeFeedbackRetainsPressureAcrossIdleAndClampsBeforeDispatch() {
        val ramp = TilePreparationRamp(8)
        assertEquals(4, ramp.update(12, true))
        assertEquals(2, ramp.feedback(12, 8, pressure = true))
        assertEquals(2, ramp.update(12))
        assertEquals(0, ramp.update(0))
        assertEquals(1, ramp.update(12, true))
        repeat(4) { assertEquals(1, ramp.feedback(12, 8, window = true, saturated = true, benefit = true)) }
        assertEquals(2, ramp.feedback(12, 8, window = true, saturated = true, benefit = true))
        assertEquals(1, ramp.feedback(12, 1))
        assertEquals(1, ramp.update(12))
        assertFailsWith<IllegalArgumentException> { ramp.feedback(12, 9) }
    }

    @Test fun startupUsesHostCeilingDemandAndFirstUsefulCompletion() {
        assertFailsWith<IllegalArgumentException> { TilePreparationRamp(0) }
        val single = TilePreparationRamp(1)
        assertEquals(1, single.update(10, useful = true))
        val ramp = TilePreparationRamp(3)
        assertEquals(2, ramp.update(10))
        assertEquals(2, ramp.update(8))
        assertEquals(3, ramp.update(7, useful = true))
        assertEquals(1, ramp.update(1))
        assertEquals(3, ramp.update(4))
        assertEquals(0, ramp.update(0))
        assertEquals(2, ramp.update(8))
    }

    @Test fun staleEpochsCannotRaiseOrLowerAdmissionAcrossIdle() {
        val policy = TileCapacity(9)
        assertNull(policy.update(8, 8, 12, CapacityEvent.FirstUseful))
        assertEquals(2, policy.update(9, 8, 12))
        assertEquals(4, policy.update(9, 8, 12, CapacityEvent.FirstUseful))
        assertEquals(4, policy.update(9, 8, 12, CapacityEvent.Window, true, true))
        assertNull(policy.update(8, 0, 0, pressure = true))
        assertEquals(5, policy.update(9, 8, 12, CapacityEvent.Window, true, true))
        assertEquals(2, policy.update(9, 8, 12, pressure = true))
        assertEquals(0, policy.update(9, 0, 12))
        assertEquals(1, policy.update(9, 8, 12, CapacityEvent.FirstUseful))
        assertEquals(2, TileCapacity(10).update(10, 8, 12))
    }

    @Test fun rejectsInvalidInputWithoutChangingState() {
        val policy = TileCapacity(0)
        assertEquals(2, policy.update(0, Int.MAX_VALUE, Int.MAX_VALUE))
        assertFailsWith<IllegalArgumentException> { policy.update(0, -1, 0) }
        assertFailsWith<IllegalArgumentException> { policy.update(0, 1, -1) }
        val invalid = intArrayOf(1, 2, 4, 0, 0)
        assertEquals(-1, tileCapacity(invalid, 8, 12, 0, 0))
        assertContentEquals(intArrayOf(1, 2, 4, 0, 0), invalid)
        assertEquals(-1, tileCapacity(IntArray(1), 8, 12, 0, 0))
        assertEquals(-1, tileCapacity(IntArray(5), 8, 12, 3, 0))
        assertEquals(-1, tileCapacity(IntArray(5), 8, 12, 0, 8))
    }
}
