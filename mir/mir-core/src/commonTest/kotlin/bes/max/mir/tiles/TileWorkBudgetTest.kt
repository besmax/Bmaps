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

    @Test fun liveShrinkDrainsRunningCallsAndGrowthWakesQueuedWork() = runTest {
        val budget = TileWorkBudget(4, 3)
        val client = budget.client()
        val releases = List(4) { CompletableDeferred<Unit>() }
        val started = mutableListOf<Int>()
        val jobs = releases.mapIndexed { index, release ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                client.prepare {
                    started += index
                    release.await()
                }
            }
        }
        assertEquals(listOf(0, 1, 2), started)
        budget.resize(2, 1)
        releases[0].complete(Unit)
        releases[1].complete(Unit)
        jobs.take(2).joinAll()
        yield()
        assertTrue(jobs[2].isActive)
        assertEquals(listOf(0, 1, 2), started)
        budget.resize(2, 2)
        yield()
        assertEquals(listOf(0, 1, 2, 3), started)
        releases.forEach { it.complete(Unit) }
        jobs.joinAll()
        assertFailsWith<IllegalArgumentException> { budget.resize(4, 4) }
        assertFailsWith<IllegalArgumentException> { budget.resize(0, 1) }
    }
}
