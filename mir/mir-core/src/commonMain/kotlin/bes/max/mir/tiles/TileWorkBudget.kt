/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Experimental shared admission for bounded tile loaders. Create one budget per
 * resource pool and one [client] per competing view. The caller bounds pending
 * work, reserves memory, selects dispatchers and owns cancellation.
 *
 * @param reads Positive maximum simultaneous source calls.
 * @param painters Positive maximum simultaneous preparation calls.
 */
class TileWorkBudget(reads: Int, painters: Int) {
    private val sources = Gate(reads)
    private val preparation = Gate(painters)

    /** Create a scheduling identity. Keep it across viewport changes. */
    fun client(): Client = Client(this)

    /** A view's share of a budget. Do not nest calls or wait on work using the same budget. */
    class Client internal constructor(private val budget: TileWorkBudget) {
        /** Run one source operation in the caller's context after cancellable admission. */
        suspend fun <T> read(work: suspend () -> T): T = budget.sources.run(this, work)

        /** Run one decode, paint or assembly operation without holding a read permit. */
        suspend fun <T> prepare(work: suspend () -> T): T = budget.preparation.run(this, work)
    }

    private class Ticket {
        val ready = CompletableDeferred<Unit>()
        var granted = false
    }

    private class Gate(private val limit: Int) {
        init { require(limit > 0) }

        private val lock = Mutex()
        private val queues = linkedMapOf<Client, ArrayDeque<Ticket>>()
        private var last: Client? = null
        private var active = 0

        suspend fun <T> run(client: Client, work: suspend () -> T): T {
            val ticket = lock.withLock {
                if (active < limit) {
                    active++
                    last = client
                    null
                } else {
                    Ticket().also { queues.getOrPut(client) { ArrayDeque() }.addLast(it) }
                }
            }
            try {
                ticket?.ready?.await()
                currentCoroutineContext().ensureActive()
                return work()
            } finally {
                withContext(NonCancellable) {
                    val next = lock.withLock {
                        if (ticket != null && !ticket.granted) {
                            val queue = queues.getValue(client)
                            queue.remove(ticket)
                            if (queue.isEmpty()) queues.remove(client)
                            null
                        } else {
                            active--
                            grant()
                        }
                    }
                    next?.ready?.complete(Unit)
                }
            }
        }

        private fun grant(): Ticket? {
            if (queues.isEmpty() || active >= limit) return null
            val client = queues.keys.firstOrNull { it !== last } ?: queues.keys.first()
            val queue = queues.remove(client)!!
            val ticket = queue.removeFirst()
            if (queue.isNotEmpty()) queues[client] = queue
            ticket.granted = true
            active++
            last = client
            return ticket
        }
    }
}
