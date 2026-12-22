/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Open a managed renderer on the confined owner thread. Only one presenter may consume ticks. */
fun openMirRenderer(owner: CoroutineScope, limits: TileLimits): MirResult<MirRenderer> =
    openMirRenderer(owner, limits, null)

/** Open a managed renderer with an optional shared [budget] alongside the per-view [limits]. */
fun openMirRenderer(owner: CoroutineScope, limits: TileLimits, budget: TileWorkBudget?): MirResult<MirRenderer> {
    val ticks = Channel<Long>(Channel.CONFLATED)
    return when (val result = openTileStream(owner, limits, budget) { ticks.trySend(it) }) {
        is MirResult.Err -> result
        is MirResult.Ok -> MirResult.Ok(MirRenderer(result.value as OwnerStream, ticks))
    }
}

/** Application-owned plane renderer. All operations run on the opening thread. */
class MirRenderer internal constructor(
    private val stream: OwnerStream,
    private val ticks: Channel<Long>,
) {
    init {
        stream.onTermination { ticks.close() }
    }

    private val current = MutableStateFlow<SceneViewport?>(null)
    private var generation = 0L

    /** Last accepted viewport, cleared on suspension. */
    val viewport = current.asStateFlow()

    /** Apply a complete layer transaction. Retain source instances across unchanged registrations. */
    suspend fun layers(content: MirTileLayers.() -> Unit): MirResult<Unit> {
        return layers(MirTileLayers.snapshot(content))
    }

    /** Apply an already evaluated declaration atomically. */
    suspend fun layers(snapshot: MirTileLayers) = stream.transaction(snapshot.sources, snapshot.placements)

    /** Attach a surface or replace its camera snapshot. */
    fun update(viewport: SceneViewport, surfaceGeneration: Long): MirResult<Unit> =
        stream.update(viewport, surfaceGeneration).also {
            if (it is MirResult.Ok) {
                generation = surfaceGeneration
                current.value = viewport
            }
        }

    /** Await demand and compare the generation before drawing. The channel closes after owner work drains. */
    suspend fun awaitFrame(): Long = ticks.receive()

    /** Request a display tick after staging progress or a dropped submission. */
    fun requestFrame() {
        if (current.value != null) ticks.trySend(generation)
    }

    /** Borrow synchronously and always release, including when the presenter throws. */
    fun draw(nowNanos: Long, present: (TileFrame) -> TileSubmission): MirResult<Unit> {
        val frame = when (val result = stream.acquire(nowNanos)) {
            is MirResult.Err -> return result
            is MirResult.Ok -> result.value
        }
        var result = TileSubmission.Dropped
        val released: MirResult<Unit>
        try {
            result = present(frame)
        } finally {
            released = stream.finish(frame, result)
        }
        return released
    }

    /** Retry visible failed addresses once. */
    fun retryFailed(id: LayerId) = stream.retryFailed(id)

    /** Drain the old generation before binding a newer surface. */
    suspend fun suspendSurface(surfaceGeneration: Long) = stream.suspendSurface(surfaceGeneration).also {
        if (it is MirResult.Ok) current.value = null
    }

    /** Drain work and close the tick channel. Readers remain caller-owned. */
    suspend fun close() = stream.close().also {
        if (it is MirResult.Ok) {
            current.value = null
            ticks.close()
        }
    }
}
