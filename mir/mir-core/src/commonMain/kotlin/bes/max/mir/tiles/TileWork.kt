/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import bes.max.mir.graphics.TextureImage
import kotlinx.coroutines.*

internal data class Input(val id: LayerId, val address: TileAddress)
internal val Cell.input get() = Input(layer, target.address)
internal val TileTarget.size get() = outputWidth.toLong() * outputHeight * 4
internal data class Output(val input: Input, val target: TileTarget)
internal val Cell.output get() = Output(input, target)

private class Attempt(val cell: Cell, val paint: Boolean, val scratch: Long, val reservation: Long) {
    lateinit var job: Job
}

internal class TileWork(
    private val scope: CoroutineScope,
    private val limits: TileLimits,
    private val changed: () -> Unit,
    private val client: TileWorkBudget.Client?,
) {
    private val thread = tileThread()
    private val packing = mutableMapOf<Page, Job>()
    private var pages = emptySet<Page>()
    private var byInput = emptyMap<Input, Page>()
    private val dirtyPages = mutableSetOf<Page>()
    private val waiting = ArrayDeque<Cell>()
    private var remaining = emptyList<Cell>().iterator()
    private val active = mutableMapOf<Input, Attempt>()
    private val bytes = linkedMapOf<Input, ByteArray>()
    val images = linkedMapOf<Output, TextureImage>()
    val errors = mutableMapOf<Input, MirError>()
    private var layers = emptyMap<LayerId, TileLayer>()
    private var wanted = emptyMap<Input, Cell>()
    private var pinned = emptySet<Output>()
    private var encoded = 0L
    private var decoded = 0L
    private var assembly = 0L
    private var scratch = 0L
    private var blocked = false
    private var paused = true
    private var pumping = false
    val limited get() = blocked && active.isEmpty() && packing.isEmpty()
    val pending get() = active.isNotEmpty() || packing.isNotEmpty()

    fun reconcile(plan: Plan, registrations: List<TileLayer>, retained: Long) {
        assembly = retained + plan.pages.filter { it.cells.size > 1 }.sumOf { it.size }
        layers = registrations.associateBy { it.id }
        wanted = plan.cells.associateBy { it.input }
        pinned = plan.cells.mapTo(mutableSetOf()) { it.output }
        pages = plan.pages.toSet()
        packing.filterKeys { it !in pages }.values.toList().forEach { it.cancel() }
        byInput = buildMap { for (page in pages) for (cell in page.cells) put(cell.input, page) }
        dirtyPages.clear()
        dirtyPages.addAll(pages.filter { it.cells.size > 1 && it.members != it.cells.size })
        waiting.clear()
        remaining = plan.cells.iterator()
        errors.keys.retainAll(wanted.keys)
        active.values.toList().forEach {
            val current = wanted[it.cell.input]
            if (current == null || it.paint && current.target != it.cell.target) it.job.cancel()
        }
        blocked = false
        paused = false
        pump()
    }

    suspend fun drain(ids: Set<LayerId>? = null, clearBytes: Set<LayerId> = emptySet()) {
        paused = true
        val jobs = active.filter { (input, a) ->
            ids == null || input.id in clearBytes || a.paint && input.id in ids
        }.values.map { it.job } + packing.filterKeys { ids == null || it.layer in ids }.values
        jobs.forEach { it.cancel() }
        jobs.joinAll()
        if (ids != null) {
            images.keys.filter { it.input.id in ids }.forEach { decoded -= images.remove(it)!!.rgba.size }
            bytes.keys.filter { it.id in clearBytes }.forEach { encoded -= bytes.remove(it)!!.size }
            errors.entries.removeAll { it.key.id in clearBytes || it.key.id in ids && it.value != MirError.Missing }
        }
    }

    fun clear() {
        pages = emptySet()
        byInput = emptyMap()
        dirtyPages.clear()
        waiting.clear()
        remaining = emptyList<Cell>().iterator()
        bytes.clear()
        images.clear()
        errors.clear()
        wanted = emptyMap()
        layers = emptyMap()
        pinned = emptySet()
    }

    private fun reserve(cell: Cell, paint: Boolean, cost: TileCost): Attempt? {
        val temp = if (paint) cost.paintScratchBytes else cost.readScratchBytes
        if (temp > limits.maxWorkingBytes - scratch) return null
        val amount = if (paint) cell.target.size else cost.maxReadBytes
        if (paint) {
            if (amount > Int.MAX_VALUE || amount > limits.maxDecodedBytes) return null
            while (amount > limits.maxDecodedBytes - assembly - decoded) {
                val key = images.keys.firstOrNull { it !in pinned } ?: return null
                decoded -= images.remove(key)!!.rgba.size
            }
            decoded += amount
        } else {
            if (amount > limits.maxEncodedBytes) return null
            while (amount > limits.maxEncodedBytes - encoded) {
                val key = bytes.keys.firstOrNull {
                    it !in active && (it !in wanted || wanted[it]?.output in images || it in errors)
                } ?: return null
                encoded -= bytes.remove(key)!!.size
            }
            encoded += amount
        }
        scratch += temp
        return Attempt(cell, paint, temp, amount)
    }

    private suspend fun <T> prepare(work: suspend () -> T): T = withContext(Dispatchers.Default) {
        if (client == null) work() else client.prepare(work)
    }

    private fun pack() {
        for (page in dirtyPages.toList()) {
            if (packing.size + active.values.count { it.paint } >= limits.maxPainters) return
            if (page in packing || page.size > limits.maxWorkingBytes - scratch) continue
            dirtyPages.remove(page)
            if (page.cells.any { it.output !in images && it.input !in errors }) continue
            val parts = page.cells.mapNotNull { cell -> images[cell.output]?.let { cell to it } }
            if (parts.size == page.members) continue
            scratch += page.size
            packing[page] = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    yield()
                    val image = prepare { page.assemble(parts) }
                    ensureActive()
                    page.ready = image
                    page.members = parts.size
                } finally {
                    packing.remove(page)
                    scratch -= page.size
                    if (!paused && scope.isActive) {
                        pump()
                        changed()
                    }
                }
            }
        }
    }

    private fun pump() {
        check(tileThread() == thread) { "TileStream requires a confined owner dispatcher" }
        if (paused || pumping || !scope.isActive) return
        pumping = true
        try {
            pack()
            var paints = active.values.count { it.paint }
            var reads = active.size - paints
            while (true) {
                while (remaining.hasNext() && waiting.size < limits.maxQueued) {
                    val cell = remaining.next()
                    if (cell.input !in errors && cell.output !in images) waiting.addLast(cell)
                }
                val paintIndex = if (paints + packing.size < limits.maxPainters) waiting.indexOfFirst {
                    it.input !in active && it.input in bytes
                } else -1
                val index = if (paintIndex >= 0) paintIndex else waiting.indexOfFirst { cell ->
                    cell.input !in active && if (cell.input in bytes) paints + packing.size < limits.maxPainters
                    else reads < limits.maxReads
                }
                if (index < 0) break
                val cell = waiting.removeAt(index)
                val key = cell.input
                if (key in errors || cell.output in images) continue
                val layer = layers.getValue(cell.layer)
                val data = bytes[key]
                val attempt = reserve(cell, data != null, layer.cost)
                if (attempt == null) {
                    if (active.isNotEmpty() || packing.isNotEmpty()) {
                        waiting.addFirst(cell)
                        break
                    }
                    blocked = true
                    continue
                }
                if (data == null) {
                    // Keep the address in the bounded window until its paint has a reservation.
                    waiting.addFirst(cell)
                    reads++
                } else paints++
                dispatch(attempt, layer, data)
            }
        } finally {
            pumping = false
        }
    }

    private fun dispatch(attempt: Attempt, layer: TileLayer, data: ByteArray?) {
        val cell = attempt.cell
        val key = cell.input
        active[key] = attempt
        attempt.job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                yield()
                check(tileThread() == thread)
                if (data == null) read(layer, key) else paint(layer, cell, data)
            } catch (cancelled: CancellationException) {
                if (isActive) errors[key] = MirError.SourceFailure
                throw cancelled
            } catch (_: Exception) {
                if (isActive) errors[key] = MirError.SourceFailure
            } finally {
                scratch -= attempt.scratch
                if (attempt.paint) decoded -= attempt.reservation else encoded -= attempt.reservation
                active.remove(key)
                if (!paused && scope.isActive) {
                    val page = byInput[key]
                    if (page != null && page.cells.size > 1) dirtyPages += page
                    pump()
                    if (key in errors || attempt.paint && page?.cells?.size == 1 || !pending) changed()
                }
            }
        }
    }

    private suspend fun read(layer: TileLayer, key: Input) {
        suspend fun fetch() = layer.reader.read(key.address, layer.cost.maxReadBytes)
        val result = if (client == null) fetch() else client.read { fetch() }
        currentCoroutineContext().ensureActive()
        when (result) {
            is MirResult.Err -> errors[key] = result.reason
            is MirResult.Ok -> {
                val data = result.value
                if (data.size > layer.cost.maxReadBytes) errors[key] = MirError.SourceFailure
                else {
                    bytes[key] = data
                    encoded += data.size
                }
            }
        }
    }

    private suspend fun paint(layer: TileLayer, cell: Cell, data: ByteArray) {
        val target = cell.target
        val result = prepare { layer.painter.paint(target, data) }
        currentCoroutineContext().ensureActive()
        val image = (result as? MirResult.Ok)?.value
        if (image == null || image.width != target.outputWidth || image.height != target.outputHeight ||
            image.rgba.size.toLong() != target.size || image.quadrantAtlas || image.preview != null || image.indexed != null
        ) {
            errors[cell.input] = MirError.SourceFailure
        } else {
            images[cell.output] = image
            decoded += target.size
        }
    }
}
