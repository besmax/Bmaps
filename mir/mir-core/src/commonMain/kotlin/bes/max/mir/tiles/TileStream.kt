/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import bes.max.mir.graphics.GraphicsFrame
import kotlinx.coroutines.*
import kotlin.coroutines.ContinuationInterceptor

/** Synchronous presentation outcome. */
enum class TileSubmission {
    /** Accepted by the presenter. */
    Submitted,
    /** Retry only on new demand or an explicit tick. */
    Dropped,
    /** Revoke this surface immediately. */
    ContextLost,
}

/** Borrowed immutable snapshot valid through finish. */
interface TileFrame {
    /** Monotonic borrow number. */
    val sequence: Long
    /** Host surface token. */
    val surfaceGeneration: Long
    /** Another transition tick is useful. */
    val animating: Boolean
    /** Pose used for all geometry. */
    val viewport: SceneViewport
    /** Base quads in placement order. */
    val graphics: GraphicsFrame
    /** Visible work remains. */
    val pending: Boolean
    /** Distinct absent addresses. */
    val missing: Int
    /** Distinct errors awaiting explicit retry. */
    val failed: Int
    /** Coverage could not fit the configured limits. */
    val limited: Boolean
}

/** Single-owner demand and frame loop. Keep the owner dispatcher alive until close returns. */
interface TileStream {
    /** Atomically replace ordered registrations and drain retired callbacks before returning. */
    suspend fun replace(layers: List<TileLayer>): MirResult<Unit>
    /** Set order, opacity and forced levels atomically for all registered IDs. */
    fun compose(order: List<TilePlacement>): MirResult<Unit>
    /** Attach or move the camera. Use increasing positive tokens across detachments. */
    fun update(viewport: SceneViewport, surfaceGeneration: Long): MirResult<Unit>
    /** Retry failures under continuous demand, excluding missing addresses. */
    fun retryFailed(layer: LayerId): MirResult<Unit>
    /** Borrow one frame at a nondecreasing monotonic timestamp in nanoseconds. */
    fun acquire(nowNanos: Long): MirResult<TileFrame>
    /** Release the exact current borrow once in a finally block. */
    fun finish(frame: TileFrame, result: TileSubmission): MirResult<Unit>
    /** Cancel and drain the retiring surface before reattachment. */
    suspend fun suspendSurface(surfaceGeneration: Long): MirResult<Unit>
    /** Drain all work without disposing caller-owned readers. Finish any borrow first. */
    suspend fun close(): MirResult<Unit>
}

/**
 * Open detached on a confined [owner] dispatcher. [requestFrame] must post a tick for the
 * supplied generation without throwing or reentering. Call all operations on this thread.
 * Returns [MirError.DriverFailure] when the native planner is unavailable.
 * Plan work is bounded to one million visits. Frame ceilings must fit GraphicsFrame.
 */
fun openTileStream(
    owner: CoroutineScope,
    limits: TileLimits,
    requestFrame: (surfaceGeneration: Long) -> Unit,
): MirResult<TileStream> = openTileStream(owner, limits, null, requestFrame)

/**
 * Open a stream with optional shared worker admission in addition to [limits].
 * Supply the same [budget] to competing views. Local byte reservations remain
 * charged while waiting. The owner and borrow rules of [TileStream] still apply.
 */
fun openTileStream(
    owner: CoroutineScope,
    limits: TileLimits,
    budget: TileWorkBudget?,
    requestFrame: (surfaceGeneration: Long) -> Unit,
): MirResult<TileStream> = with(limits) {
    when {
        owner.coroutineContext[ContinuationInterceptor] in listOf(null, Dispatchers.Default, Dispatchers.Unconfined) ->
            MirResult.Err(MirError.InvalidArgument)
        !owner.isActive -> MirResult.Err(MirError.Closed)
        maxReads <= 0 || maxPainters <= 0 || maxQueued <= 0 || maxPlanWork !in 1..1_000_000 ||
            maxDraws !in 1..10000 || maxImages !in 1..64 || maxUploadBytes <= 0 ||
            maxVisibleBytes <= 0 || maxEncodedBytes <= 0 || maxDecodedBytes <= 0 || maxWorkingBytes <= 0 ->
            MirResult.Err(MirError.InvalidArgument)
        !mirNativeAvailable() -> MirResult.Err(MirError.DriverFailure)
        else -> MirResult.Ok(OwnerStream(owner, limits, requestFrame, budget?.client()))
    }
}
