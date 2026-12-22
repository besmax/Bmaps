/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import bes.max.mir.graphics.*
import kotlinx.coroutines.*

private class Frame(
    override val sequence: Long,
    override val surfaceGeneration: Long,
    override val viewport: SceneViewport,
    override val graphics: GraphicsFrame,
    override val pending: Boolean,
    override val missing: Int,
    override val failed: Int,
    override val limited: Boolean,
    override val animating: Boolean = false,
) : TileFrame

internal class OwnerStream(
    owner: CoroutineScope,
    private val limits: TileLimits,
    private val request: (Long) -> Unit,
    client: TileWorkBudget.Client?,
) : TileStream {
    private val presentation = TilePresentation(limits)
    private val thread = tileThread()
    private val lifetime = SupervisorJob(owner.coroutineContext[Job])
    private val work = TileWork(CoroutineScope(owner.coroutineContext + lifetime), limits, ::wake, client)
    private var layers = emptyList<TileLayer>()
    private var order = emptyList<TilePlacement>()
    private var view: SceneViewport? = null
    private var generation = 0L
    private var sequence = 0L
    private var time = -1L
    private var borrow: Frame? = null
    private var drain: CompletableDeferred<Unit>? = null
    private var closing: CompletableDeferred<Unit>? = null
    private var lost = false
    private var dirty = false
    private var plan = Plan(emptyList(), false)

    internal fun onTermination(action: () -> Unit) {
        lifetime.invokeOnCompletion { action() }
    }

    private fun conflict() = when {
        thread != tileThread() -> MirResult.Err(MirError.WrongThread)
        closing != null || !lifetime.isActive -> MirResult.Err(MirError.Closed)
        borrow != null || drain != null -> MirResult.Err(MirError.Busy)
        else -> null
    }

    private fun wake() {
        if (view == null || lost || dirty || closing != null || !lifetime.isActive) return
        dirty = true
        if (borrow == null && drain == null) request(generation)
    }

    private suspend fun retire(ids: Set<LayerId>? = null, reset: Set<LayerId> = emptySet()) {
        val done = CompletableDeferred<Unit>()
        drain = done
        try {
            withContext(NonCancellable) { work.drain(ids, reset) }
        } finally {
            drain = null
            done.complete(Unit)
        }
    }

    override suspend fun replace(layers: List<TileLayer>) = transaction(layers, null)

    internal suspend fun transaction(layers: List<TileLayer>, placements: List<TilePlacement>?): MirResult<Unit> {
        conflict()?.let { return it }
        currentCoroutineContext().ensureActive()
        val next = layers.map { it.copy(levels = it.levels.toList(), coverage = it.coverage.toList()) }
        if (placements == order && next == this.layers && next.indices.all { i ->
                next[i].reader === this.layers[i].reader
            }) return MirResult.Ok(Unit)
        val byId = next.associateBy { it.id }
        if (byId.size != next.size || next.any { !it.valid() }) return MirResult.Err(MirError.InvalidArgument)
        if (placements != null && !validOrder(placements, byId)) return MirResult.Err(MirError.InvalidArgument)
        val reset = mutableSetOf<LayerId>()
        val retired = mutableSetOf<LayerId>()
        for (old in this.layers) {
            val new = byId[old.id]
            if (new == null || new.sourceId != old.sourceId || new.sourceRevision != old.sourceRevision) {
                reset += old.id
            } else {
                if (new.levels != old.levels || new.coverage != old.coverage ||
                    new.painter != old.painter && new.paintRevision == old.paintRevision
                ) return MirResult.Err(MirError.InvalidArgument)
                if (new.reader !== old.reader || new.cost != old.cost) reset += old.id
                if (new.paintRevision != old.paintRevision) retired += old.id
            }
        }
        val previous = order.associateBy { it.id }
        order = placements?.toList() ?: next.map { layer ->
            val old = previous[layer.id]
            TilePlacement(layer.id, old?.opacity ?: 1f, old?.forcedLevel?.takeIf { id -> layer.levels.any { it.id == id } })
        }
        if (retired.isNotEmpty() || reset.isNotEmpty()) presentation.reset()
        this.layers = next
        withContext(NonCancellable) {
            if (retired.isNotEmpty() || reset.isNotEmpty()) {
                retire(retired + reset, reset)
                plan = plan.copy(pages = plan.pages.filter { it.layer !in retired && it.layer !in reset })
            }
            if (closing == null && lifetime.isActive) refresh()
        }
        if (closing != null || !lifetime.isActive) return MirResult.Err(MirError.Closed)
        return MirResult.Ok(Unit)
    }

    override fun compose(order: List<TilePlacement>): MirResult<Unit> {
        conflict()?.let { return it }
        val ids = layers.associateBy { it.id }
        if (!validOrder(order, ids)) return MirResult.Err(MirError.InvalidArgument)
        this.order = order.toList()
        refresh()
        return MirResult.Ok(Unit)
    }

    override fun update(viewport: SceneViewport, surfaceGeneration: Long): MirResult<Unit> {
        conflict()?.let { return it }
        if (surfaceGeneration <= 0 || viewport.width > 65535 || viewport.height > 65535)
            return MirResult.Err(MirError.InvalidArgument)
        if (lost || view != null && generation != surfaceGeneration) return MirResult.Err(MirError.AlreadyAttached)
        if (view == null && surfaceGeneration <= generation) return MirResult.Err(MirError.StaleSource)
        generation = surfaceGeneration
        view = viewport
        refresh()
        return MirResult.Ok(Unit)
    }

    private fun refresh() {
        val viewport = view ?: return
        if (lost) return
        val prev = plan.cells.associate { it.layer to it.target.address.level }
        val existing = plan.pages.associateBy { it.key }
        val next = admit(layers, order, viewport, limits, prev)
        plan = next.copy(pages = next.pages.map { existing[it.key] ?: it })
        work.reconcile(plan, layers, presentation.prepare(plan, work))
        wake()
    }

    override fun retryFailed(layer: LayerId): MirResult<Unit> {
        conflict()?.let { return it }
        if (layers.none { it.id == layer }) return MirResult.Err(MirError.Missing)
        work.errors.entries.removeAll { it.key.id == layer && it.value != MirError.Missing }
        refresh()
        return MirResult.Ok(Unit)
    }

    override fun acquire(nowNanos: Long): MirResult<TileFrame> {
        conflict()?.let { return it }
        val viewport = view?.takeUnless { lost } ?: return MirResult.Err(MirError.Detached)
        if (nowNanos < 0 || nowNanos < time) return MirResult.Err(MirError.InvalidArgument)
        time = nowNanos
        dirty = false
        val scene = presentation.draw(viewport, plan, order, work, time)
        val missing = work.errors.values.count { it == MirError.Missing }
        val frame = Frame(++sequence, generation, viewport,
            scene.graphics,
            work.pending, missing, work.errors.size - missing, plan.limited || work.limited, scene.animating)
        borrow = frame
        return MirResult.Ok(frame)
    }

    override fun finish(frame: TileFrame, result: TileSubmission): MirResult<Unit> {
        if (tileThread() != thread) return MirResult.Err(MirError.WrongThread)
        if (frame !== borrow) return MirResult.Err(MirError.InvalidArgument)
        borrow = null
        presentation.finish(result)
        if (result == TileSubmission.Submitted && frame.animating) dirty = true
        if (result == TileSubmission.ContextLost) {
            lost = true
            dirty = false
        } else if (dirty && lifetime.isActive) request(generation)
        return MirResult.Ok(Unit)
    }

    override suspend fun suspendSurface(surfaceGeneration: Long): MirResult<Unit> {
        conflict()?.let { return it }
        if (view == null || generation != surfaceGeneration) return MirResult.Err(MirError.StaleSource)
        presentation.reset()
        view = null
        lost = false
        dirty = false
        retire()
        return MirResult.Ok(Unit)
    }

    override suspend fun close(): MirResult<Unit> {
        if (thread != tileThread()) return MirResult.Err(MirError.WrongThread)
        if (borrow != null) return MirResult.Err(MirError.Busy)
        val other = closing
        if (other != null) {
            withContext(NonCancellable) { other.await() }
            return MirResult.Ok(Unit)
        }
        val done = CompletableDeferred<Unit>()
        closing = done
        withContext(NonCancellable) {
            drain?.await()
            lifetime.cancelAndJoin()
            presentation.reset()
            work.clear()
            layers = emptyList()
            order = emptyList()
            plan = Plan(emptyList(), false)
            view = null
            done.complete(Unit)
        }
        return MirResult.Ok(Unit)
    }
}


private fun validOrder(order: List<TilePlacement>, ids: Map<LayerId, TileLayer>) =
    order.size == ids.size && order.map { it.id }.toSet() == ids.keys &&
        order.all { p -> p.opacity in 0f..1f &&
            (p.forcedLevel == null || ids.getValue(p.id).levels.any { it.id == p.forcedLevel }) }
