/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withContext

sealed interface MirEvent {
    data object SurfaceAttached : MirEvent
    data object SurfaceDetached : MirEvent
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
    private var closed = false
    private var draining = false

    /** Single-consumer stream. Overflow discards the oldest event. Close ends collection after drain. */
    val events: Flow<MirEvent> = queue.receiveAsFlow()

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

    fun submit(commands: List<CameraCommand>, timestampNanos: Long): MirResult<CameraSnapshot> {
        unavailable()?.let { return it }
        if (commands.isEmpty() || timestampNanos < 0 || commands.any { !it.isValid() }) {
            return MirResult.Err(MirError.InvalidArgument)
        }
        return driver.submit(commands, timestampNanos).also {
            if (it is MirResult.Ok) queue.trySend(MirEvent.CameraChanged(it.value))
        }
    }

    fun snapshot(): MirResult<CameraSnapshot> = unavailable() ?: driver.snapshot()

    /** Pass null to remove a layer. On success the previous source has finished all reads. */
    suspend fun setLayer(id: LayerId, source: MirByteSource?): MirResult<Unit> {
        unavailable()?.let { return it }
        if (id.value.isBlank()) return MirResult.Err(MirError.InvalidArgument)
        val next = source?.let { LayerSource(it, driver::isOwnerThread) }
        val result = driver.setLayer(id, next)
        if (result is MirResult.Err) return result

        val previous = if (next == null) layers.remove(id) else layers.put(id, next)
        if (previous != null) drain(listOf(previous))
        return result
    }

    suspend fun close(): MirResult<Unit> {
        if (!driver.isOwnerThread()) return MirResult.Err(MirError.WrongThread)
        if (draining) return MirResult.Err(MirError.Busy)
        if (closed) return MirResult.Ok(Unit)
        closed = true
        withContext(NonCancellable) {
            drain(layers.values)
            layers.clear()
            driver.close()
            queue.close()
        }
        return MirResult.Ok(Unit)
    }

    private suspend fun drain(sources: Collection<LayerSource>) {
        draining = true
        try {
            withContext(NonCancellable) { sources.flatMap { it.retire() }.joinAll() }
        } finally {
            draining = false
        }
    }

    private fun unavailable(): MirResult.Err? = when {
        !driver.isOwnerThread() -> MirResult.Err(MirError.WrongThread)
        closed -> MirResult.Err(MirError.Closed)
        draining -> MirResult.Err(MirError.Busy)
        else -> null
    }
}
