/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.tiles.InspectionRecovery
import kotlin.test.*

class InspectionRecoveryTest {
    @Test fun siblingsShareOneAttemptUntilTheParentLeavesCoverage() {
        val recovery = InspectionRecovery<String>()
        recovery.retain(setOf("a", "b"))
        assertTrue(recovery.start("a"))
        assertFalse(recovery.start("a"))
        recovery.retain(setOf("a"))
        assertFalse(recovery.start("a"))
        recovery.retain(emptySet())
        assertTrue(recovery.start("a"))
    }

    @Test fun cancellationReleasesOnlyTheInterruptedAttempt() {
        val recovery = InspectionRecovery<String>()
        assertTrue(recovery.start("a"))
        assertTrue(recovery.start("b"))
        recovery.cancel("a")
        assertTrue(recovery.start("a"))
        assertFalse(recovery.start("b"))
    }
}

class RecoveryCompletionTest {
    @Test fun failedRefreshKeepsPixelsOnlyWhileResidentAndCancellationAllowsRetry() {
        val recovery = InspectionRecovery<String>()
        assertTrue(recovery.start("a"))
        assertTrue(recovery.keepCached("a", cancelled = true, resident = true, refreshed = false))
        assertTrue(recovery.start("a"))
        assertFalse(recovery.keepCached("a", cancelled = false, resident = false, refreshed = false))
        assertFalse(recovery.keepCached("a", cancelled = false, resident = true, refreshed = true))
        assertTrue(recovery.keepCached("a", cancelled = false, resident = true, refreshed = false))
        assertFalse(recovery.start("a"))
    }
}

class RecoveryQueueTest {
    @Test fun skippedSiblingsDoNotReservePainterCapacity() {
        val recovery = InspectionRecovery<String>()
        val queued = mutableSetOf<String>()
        assertTrue(recovery.offer("parent", queued))
        assertFalse(recovery.offer("parent", queued))
        assertTrue(recovery.start("parent"))
        assertFalse(recovery.offer("parent", mutableSetOf()))
    }
}
