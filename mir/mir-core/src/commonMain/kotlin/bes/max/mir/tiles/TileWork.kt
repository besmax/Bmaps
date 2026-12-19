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
) {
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
    val limited get() = blocked
    val pending get() = active.isNotEmpty() || (!blocked && wanted.values.any { it.output !in images && it.input !in errors })

    fun reconcile(plan: Plan, registrations: List<TileLayer>, retained: Long) {
        assembly = retained + plan.pages.filter { it.cells.size > 1 }.sumOf { it.size }
        layers = registrations.associateBy { it.id }
        wanted = plan.cells.associateBy { it.input }
        pinned = plan.cells.mapTo(mutableSetOf()) { it.output }
        errors.keys.retainAll(wanted.keys)
        active.values.toList().forEach {
            val current = wanted[it.cell.input]
            if (current == null || it.paint && current.target != it.cell.target) it.job.cancel()
        }
        paused = false
        pump()
    }

    suspend fun drain(ids: Set<LayerId>? = null, clearBytes: Set<LayerId> = emptySet()) {
        paused = true
        val jobs = active.filterKeys { ids == null || it.id in ids }.values.map { it.job }
        jobs.forEach { it.cancel() }
        jobs.joinAll()
        if (ids != null) {
            images.keys.filter { it.input.id in ids }.forEach { decoded -= images.remove(it)!!.rgba.size }
            bytes.keys.filter { it.id in clearBytes }.forEach { encoded -= bytes.remove(it)!!.size }
            errors.keys.removeAll { it.id in ids }
        }
    }

    fun clear() {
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

    private fun pump() {
        if (paused || pumping || !scope.isActive) return
        pumping = true
        try {
            blocked = false
            for (cell in wanted.values) {
                val key = cell.input
                if (key in active || key in errors || cell.output in images) continue
                val layer = layers.getValue(cell.layer)
                val data = bytes[key]
                val paint = data != null
                val ceiling = if (paint) limits.maxPainters else limits.maxReads
                if (active.values.count { it.paint == paint } >= ceiling) continue
                val attempt = reserve(cell, paint, layer.cost)
                if (attempt == null) {
                    blocked = true
                    continue
                }
                active[key] = attempt
                attempt.job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        yield()
                        if (data == null) read(layer, key) else paint(layer, cell, data)
                    } catch (cancelled: CancellationException) {
                        if (isActive) errors[key] = MirError.SourceFailure
                        throw cancelled
                    } catch (_: Exception) {
                        if (isActive) errors[key] = MirError.SourceFailure
                    } finally {
                        scratch -= attempt.scratch
                        if (paint) decoded -= attempt.reservation else encoded -= attempt.reservation
                        active.remove(key)
                        if (!paused && scope.isActive) {
                            pump()
                            changed()
                        }
                    }
                }
            }
        } finally {
            pumping = false
        }
    }

    private suspend fun read(layer: TileLayer, key: Input) {
        val result = layer.reader.read(key.address, layer.cost.maxReadBytes)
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
        val result = withContext(Dispatchers.Default) { layer.painter.paint(target, data) }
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
