/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TileWorkBudgetTest {
    @Test fun shareCapacityAcrossViewsAndRotateAtRelease() = runTest {
        val budget = TileWorkBudget(1, 1)
        val a = budget.client()
        val b = budget.client()
        val gate = CompletableDeferred<Unit>()
        val order = mutableListOf<Int>()
        val jobs = listOf(a, a, a, b).mapIndexed { index, client ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                client.prepare {
                    order += index
                    gate.await()
                }
            }
        }
        b.read { order += 4 }
        assertEquals(listOf(0, 4), order)
        gate.complete(Unit)
        jobs.joinAll()
        assertEquals(listOf(0, 4, 3, 1, 2), order)
    }

    @Test fun cancelledWaitersAndThrownWorkReleaseCapacity() = runTest {
        val client = TileWorkBudget(1, 1).client()
        val first = launch(start = CoroutineStart.UNDISPATCHED) { client.read { awaitCancellation() } }
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) { client.read { fail("cancelled waiter ran") } }
        waiting.cancelAndJoin()
        first.cancelAndJoin()
        assertFailsWith<IllegalStateException> { client.read { error("source") } }
        assertEquals(42, client.read { 42 })
        assertFailsWith<IllegalArgumentException> { TileWorkBudget(0, 1) }
        assertFailsWith<IllegalArgumentException> { TileWorkBudget(1, 0) }
    }

    @Test fun cancellationAfterGrantCannotLeakTheSlot() = runTest {
        val client = TileWorkBudget(1, 1).client()
        lateinit var waiting: Job
        client.prepare {
            waiting = launch(start = CoroutineStart.UNDISPATCHED) { client.prepare { fail("late grant") } }
        }
        waiting.cancelAndJoin()
        assertEquals(3, client.prepare { 3 })
    }
}
