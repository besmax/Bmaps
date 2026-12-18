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
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MarkerHandoffTest {
    private val state = MarkerHandoffState(generation = 4)
    private val actions = mutableListOf<Long>()

    private fun frame(revision: Long, confirmed: Boolean = true) = MarkerHandoffFrame(4, revision, confirmed)

    @Test
    fun onlyOneOwnerCanActivateAtEveryStepOfMotionPreparationAndReversal() {
        assertNull(state.selection)
        assertTrue(state.select(12, frame(1), settled = false))
        val moving = verifyOwner(12, MarkerHandoffOwner.Gpu)
        state.panelPlaced(moving.target, true)
        for (revision in 2L..20L) {
            assertTrue(state.sample(12, frame(revision), settled = false))
            assertSame(moving, verifyOwner(12, MarkerHandoffOwner.Gpu))
        }

        assertTrue(state.sample(12, frame(21), settled = true))
        val waiting = verifyOwner(12, MarkerHandoffOwner.Gpu)
        assertTrue(waiting.target.settled)
        state.panelPlaced(waiting.target, false)
        assertSame(waiting, verifyOwner(12, MarkerHandoffOwner.Gpu))
        state.panelPlaced(waiting.target, true)
        val live = verifyOwner(12, MarkerHandoffOwner.Panel)
        assertSame(waiting.target, live.target)
        assertFalse(state.activate(waiting, MarkerHandoffOwner.Gpu, actions::add))
        assertFalse(state.select(12, frame(21), settled = true))

        assertTrue(state.sample(12, frame(22), settled = true))
        assertSame(live, verifyOwner(12, MarkerHandoffOwner.Panel))
        assertTrue(state.sample(12, frame(23), settled = false))
        state.panelPlaced(waiting.target, true)
        verifyOwner(12, MarkerHandoffOwner.Gpu)
        assertFalse(state.activate(live, MarkerHandoffOwner.Panel, actions::add))
    }

    @Test
    fun replacementAndReselectionDiscardOldLayoutFocusAndPointerCallbacks() {
        state.select(5, frame(1), settled = true)
        val first = verifyOwner(5, MarkerHandoffOwner.Gpu)
        state.panelPlaced(first.target, true)
        val oldPanel = verifyOwner(5, MarkerHandoffOwner.Panel)
        assertTrue(state.select(8, frame(1), settled = true))
        val other = verifyOwner(8, MarkerHandoffOwner.Gpu)
        assertFalse(state.sample(5, frame(2), settled = false))
        assertTrue(state.select(5, frame(2), settled = true))
        val current = verifyOwner(5, MarkerHandoffOwner.Gpu)
        assertNotSame(first.target, current.target)
        state.panelPlaced(first.target, true)
        state.panelPlaced(other.target, true)
        assertSame(current, verifyOwner(5, MarkerHandoffOwner.Gpu))
        state.panelPlaced(current.target, true)
        state.panelPlaced(first.target, false)
        state.remove(8)
        verifyOwner(5, MarkerHandoffOwner.Panel)
        assertFalse(state.activate(oldPanel, MarkerHandoffOwner.Panel, actions::add))
        state.remove(5)
        state.panelPlaced(current.target, true)
        assertNull(state.selection)
    }

    @Test
    fun losingPanelLayoutImmediatelyRestoresGpuAndCancelsOldPress() {
        state.select(2, frame(1), settled = true)
        val target = state.selection!!.target
        state.panelPlaced(target, true)
        val pressed = verifyOwner(2, MarkerHandoffOwner.Panel)
        state.panelPlaced(target, false)
        verifyOwner(2, MarkerHandoffOwner.Gpu)
        state.panelPlaced(target, true)
        verifyOwner(2, MarkerHandoffOwner.Panel)
        assertFalse(state.activate(pressed, MarkerHandoffOwner.Panel, actions::add))
    }

    @Test
    fun strictPicksIgnoreUnconfirmedAndStaleFramesAndCannotReviveLostEvidence() {
        assertFalse(state.select(7, frame(1, false), settled = true))
        assertFalse(state.select(7, frame(1).copy(generation = 3), settled = true))
        assertFalse(state.select(7, frame(0), settled = true))
        assertNull(state.selection)
        state.select(7, frame(5), settled = false)
        assertFalse(state.sample(7, frame(6, false), settled = true))
        assertFalse(state.sample(7, frame(4), settled = true))
        assertFalse(state.select(3, frame(4), settled = true))
        val preview = verifyOwner(7, MarkerHandoffOwner.Gpu)
        assertFalse(preview.target.settled)
        state.invalidateThrough(4)
        assertSame(preview, state.selection)
        state.invalidateThrough(5)
        assertNull(state.selection)
        assertFalse(state.select(7, frame(5), settled = true))
        assertTrue(state.select(7, frame(6), settled = true))
        state.detach()
        assertNull(state.selection)
        assertFalse(state.select(7, frame(7), settled = true))
    }

    @Test
    fun explicitlyApproximateFixedPanelKeepsItsEvidenceSeparateFromOwnership() {
        val approximate = MarkerHandoffState(generation = 4, allowApproximate = true)
        assertTrue(approximate.select(9, frame(7, false), settled = true))
        approximate.panelPlaced(approximate.selection!!.target, true)
        val panel = approximate.selection!!
        assertEquals(MarkerHandoffOwner.Panel, panel.owner)
        assertEquals(frame(7, false), approximate.frame)
        assertFalse(approximate.sample(9, frame(6), settled = false))
        assertTrue(approximate.sample(9, frame(7), settled = true))
        assertSame(panel, approximate.selection)
        assertEquals(frame(7), approximate.frame)
        assertFalse(approximate.sample(9, frame(7, false), settled = false))
    }

    private fun verifyOwner(id: Long, owner: MarkerHandoffOwner): MarkerHandoffSelection {
        val selected = state.selection!!
        assertEquals(id, selected.target.id)
        assertEquals(owner, selected.owner)
        assertEquals(owner == MarkerHandoffOwner.Gpu, selected.showGpuPreview)
        assertEquals(owner == MarkerHandoffOwner.Panel, selected.showPanel)
        actions.clear()
        for (source in MarkerHandoffOwner.entries) {
            assertEquals(source == owner, state.activate(selected, source, actions::add))
        }
        assertEquals(listOf(id), actions)
        return selected
    }
}
