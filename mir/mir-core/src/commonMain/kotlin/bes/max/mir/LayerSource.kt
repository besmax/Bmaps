/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job

internal class LayerSource(
    private var source: MirByteSource?,
    private val isOwnerThread: () -> Boolean,
) : MirByteSource {
    private val reads = mutableSetOf<Job>()

    override suspend fun read(key: String): MirResult<ByteArray> {
        if (!isOwnerThread()) return MirResult.Err(MirError.WrongThread)
        val active = source ?: return MirResult.Err(MirError.StaleSource)
        return coroutineScope {
            val read = currentCoroutineContext().job
            reads.add(read)
            try {
                coroutineScope { active.read(key) }.also { ensureActive() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                MirResult.Err(MirError.SourceFailure)
            } finally {
                reads.remove(read)
            }
        }
    }

    fun retire(): List<Job> {
        source = null
        return reads.toList().also { pending -> pending.forEach { it.cancel() } }
    }
}
