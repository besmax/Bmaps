/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withContext

/** Lifecycle or camera change published through [MirSession.events]. */
sealed interface MirEvent {
    /** The driver accepted a new surface attachment. */
    data object SurfaceAttached : MirEvent
    /** The driver successfully detached the current surface. */
    data object SurfaceDetached : MirEvent
    /**
     * A camera command batch completed.
     * @property snapshot Pose and revision committed by the batch.
     */
    data class CameraChanged(val snapshot: CameraSnapshot) : MirEvent
}

/**
 * Call session operations on the driver's single owner thread. Suspending calls require
 * a dispatcher confined to that thread. Close cancels and drains reads before driver release.
 */
class MirSession internal constructor(private val driver: MirDriver, eventCapacity: Int = 32) {
    init {
        require(eventCapacity in 1 until Channel.UNLIMITED)
    }

    private val queue = Channel<MirEvent>(eventCapacity, BufferOverflow.DROP_OLDEST)
    private val layers = mutableMapOf<LayerId, LayerSource>()
    private var attached = false
    private var teardown: CompletableDeferred<Unit>? = null
    private var retiredReads = emptyList<Job>()

    /** Single-consumer stream. Overflow discards the oldest event. Close ends collection after drain. */
    val events: Flow<MirEvent> = queue.receiveAsFlow()

    /**
     * Attaches [token] on the owner thread with positive [width] and [height] in physical pixels.
     * Emits [MirEvent.SurfaceAttached] on success. Detach the current surface before attaching another.
     */
    fun attach(token: SurfaceToken, width: Int, height: Int): MirResult<Unit> {
        unavailable()?.let { return it }
        if (width <= 0 || height <= 0) return MirResult.Err(MirError.InvalidArgument)
        if (attached) return MirResult.Err(MirError.AlreadyAttached)
        return driver.attach(token, width, height).also {
            if (it is MirResult.Ok) {
                attached = true
                queue.trySend(MirEvent.SurfaceAttached)
            }
        }
    }

    /**
     * Detaches the current surface and emits [MirEvent.SurfaceDetached] on success.
     * Returns [MirError.Detached] if the session has no attachment.
     */
    fun detach(): MirResult<Unit> {
        unavailable()?.let { return it }
        if (!attached) return MirResult.Err(MirError.Detached)
        return driver.detach().also {
            if (it is MirResult.Ok) {
                attached = false
                queue.trySend(MirEvent.SurfaceDetached)
            }
        }
    }

    /**
     * Applies nonempty [commands] in order as one transaction, tagged with the caller’s nonnegative
     * [timestampNanos]. Success publishes the resulting [CameraSnapshot]. A rejected batch leaves
     * the previous camera revision intact.
     */
    fun submit(commands: List<CameraCommand>, timestampNanos: Long): MirResult<CameraSnapshot> {
        unavailable()?.let { return it }
        if (commands.isEmpty() || timestampNanos < 0 || commands.any { !it.isValid() }) {
            return MirResult.Err(MirError.InvalidArgument)
        }
        return driver.submit(commands, timestampNanos).also {
            if (it is MirResult.Ok) queue.trySend(MirEvent.CameraChanged(it.value))
        }
    }

    /** Reads the current camera revision on the owner thread without issuing a command or event. */
    fun snapshot(): MirResult<CameraSnapshot> = unavailable() ?: driver.snapshot()

    /**
     * Registers [source] under the nonblank [id]. Pass null to remove it. On success, the previous
     * source has finished all reads. Teardown drains cancelled reads even if the caller is cancelled.
     * A conflicting retirement can return [MirError.Busy].
     */
    suspend fun setLayer(id: LayerId, source: MirByteSource?): MirResult<Unit> {
        unavailable()?.let { return it }
        if (retiredReads.isNotEmpty()) return MirResult.Err(MirError.Busy)
        if (id.value.isBlank()) return MirResult.Err(MirError.InvalidArgument)
        val next = source?.let { LayerSource(it, driver::isOwnerThread) }
        val result = driver.setLayer(id, next)
        if (result is MirResult.Err) return result

        val previous = if (next == null) layers.remove(id) else layers.put(id, next)
        val pending = previous?.retire().orEmpty()
        if (pending.isNotEmpty()) {
            // Cancellation can synchronously reenter close on the owner thread.
            retiredReads = pending
            try {
                withContext(NonCancellable) {
                    pending.forEach { it.cancel() }
                    pending.joinAll()
                }
            } finally {
                retiredReads = emptyList()
            }
        }
        return result
    }

    /**
     * Closes the session on its owner thread. Cancels and joins outstanding source reads before
     * releasing the driver and closing [events]. Teardown completes even if the coroutine is
     * cancelled. Repeated calls on the owner thread share the completed teardown.
     */
    suspend fun close(): MirResult<Unit> {
        if (!driver.isOwnerThread()) return MirResult.Err(MirError.WrongThread)
        withContext(NonCancellable) {
            val existing = teardown
            if (existing != null) {
                existing.await()
                return@withContext
            }
            val completion = CompletableDeferred<Unit>()
            teardown = completion
            try {
                val retired = retiredReads
                val current = layers.values.flatMap { it.retire() }
                layers.clear()
                current.forEach { it.cancel() }
                current.joinAll()
                retired.joinAll()
                driver.close()
                queue.close()
                completion.complete(Unit)
            } catch (failure: Throwable) {
                completion.completeExceptionally(failure)
                throw failure
            }
        }
        return MirResult.Ok(Unit)
    }

    private fun unavailable(): MirResult.Err? = when {
        !driver.isOwnerThread() -> MirResult.Err(MirError.WrongThread)
        teardown != null -> MirResult.Err(MirError.Closed)
        else -> null
    }
}
