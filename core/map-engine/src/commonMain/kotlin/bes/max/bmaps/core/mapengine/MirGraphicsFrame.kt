/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

internal data class MirGraphicsFrame(
    val width: Int,
    val height: Int,
    val draws: List<MirGraphicsQuad>,
    val outgoing: List<MirGraphicsQuad> = emptyList(),
    val rasterEnd: Int = 0,
    val backdrop: List<MirGraphicsQuad> = emptyList(),
    val rasterStart: Int = 0,
)

internal fun MirGraphicsFrame.atlasMask(slots: IntArray): Long = atlasMask { index, _ -> slots[index] }

private inline fun MirGraphicsFrame.atlasMask(slotAt: (Int, MirPixels) -> Int): Long {
    var mask = 0L
    for (index in draws.indices) {
        val image = draws[index].image
        val slot = slotAt(index, image)
        if (image.preview != null) mask = mask or (1L shl slot)
    }
    return mask
}

/** JNI derives the draw count from array lengths and copies both arrays before returning. */
internal class MirVertexBuffer {
    private var data = FloatArray(0)

    fun pack(frame: MirGraphicsFrame): FloatArray {
        val size = frame.draws.size * 9
        if (data.size != size) data = FloatArray(size)
        var offset = 0
        for (index in frame.draws.indices) {
            val draw = frame.draws[index]
            draw.xy.copyInto(data, destinationOffset = offset)
            data[offset + 8] = draw.opacity
            offset += 9
        }
        return data
    }
}

/** Physical pixel coordinates in clockwise order, starting at the top left. */
internal data class MirGraphicsQuad(val image: MirPixels, val xy: FloatArray, val opacity: Float)

/** Premultiplied RGBA8. Each instance identifies one immutable image for native uploads. */
internal class MirPixels(
    val width: Int,
    val height: Int,
    val rgba: ByteArray,
    val preview: MirPixels? = null,
) {
    val opaque = (3 until rgba.size step 4).all { rgba[it] == (-1).toByte() }
}

private const val SLOT_COUNT = 64
private const val UPLOAD_BUDGET = 8 * 1024 * 1024
// Leave room for the visible frame and textures awaiting destruction in the native queue.
private const val RETENTION_TARGET = 32 * 1024 * 1024
private const val MAX_NATIVE_DIMENSION = 65535

internal class MirSlotCache {
    private val slots = arrayOfNulls<MirPixels>(SLOT_COUNT)
    private var drawSlots = IntArray(0)
    var atlasSlots = 0L
        private set

    /** Show exactly one image per placement while the remaining pages await another submission. */
    fun stage(frame: MirGraphicsFrame): MirGraphicsFrame {
        val current = selectPages(frame)
        val faded = fade(current)
        if (frame.backdrop.isEmpty() || faded.draws.size + frame.backdrop.size > MAX_QUADS) return faded
        val resident = slots.filterNotNullTo(mutableSetOf())
        val images = faded.draws.mapTo(mutableSetOf()) { it.image }
        frame.backdrop.mapTo(images) { it.image }
        if (images.size > SLOT_COUNT || images.sumOf { if (it in resident) 0 else it.rgba.size } > UPLOAD_BUDGET) return faded
        return faded.copy(
            draws = faded.draws.toMutableList().apply { addAll(frame.rasterStart, frame.backdrop) },
            rasterStart = frame.rasterStart + frame.backdrop.size,
        )
    }

    private fun fade(frame: MirGraphicsFrame): MirGraphicsFrame {
        val old = frame.outgoing
        if (old.isEmpty() || old.size + frame.draws.size > MAX_QUADS) return frame
        // Never upload an obsolete tile after context loss or evict part of the incoming frame.
        val resident = slots.filterNotNullTo(mutableSetOf())
        val retained = old.mapNotNull { draw ->
            when {
                draw.image in resident -> draw
                draw.image.preview != null && draw.image.preview in resident -> draw.copy(image = draw.image.preview)
                else -> null
            }
        }
        if (retained.isEmpty()) return frame
        val images = frame.draws.mapTo(mutableSetOf()) { it.image }
        retained.mapTo(images) { it.image }
        if (images.size > SLOT_COUNT) return frame
        return frame.copy(draws = frame.draws.toMutableList().apply { addAll(frame.rasterEnd, retained) })
    }

    private fun selectPages(frame: MirGraphicsFrame): MirGraphicsFrame {
        if (frame.draws.none { it.image.preview != null }) return frame
        val resident = slots.filterNotNullTo(mutableSetOf())
        val pending = frame.draws.mapTo(mutableSetOf()) { it.image } - resident
        val choices = pending.associateWith { it.preview ?: it }.toMutableMap()
        fun cost(image: MirPixels) = if (image in resident) 0 else image.rgba.size
        var remaining = UPLOAD_BUDGET - choices.values.sumOf(::cost)
        for (page in pending) {
            val preview = page.preview ?: continue
            val extra = cost(page) - cost(preview)
            if (extra <= remaining) {
                choices[page] = page
                remaining -= extra
            }
        }
        if (choices.all { (page, selected) -> page === selected }) return frame
        return frame.copy(draws = frame.draws.map { draw ->
            val image = choices[draw.image]
            if (image == null || image === draw.image) draw else draw.copy(image = image)
        })
    }

    /** After a successful submission every selected preview is resident. */
    fun canAdvance(frame: MirGraphicsFrame, staged: MirGraphicsFrame): Boolean =
        frame !== staged && frame.draws.indices.any { index ->
            val image = frame.draws[index].image
            val shift = when {
                index < frame.rasterStart -> 0
                index < frame.rasterEnd -> staged.rasterStart - frame.rasterStart
                else -> staged.draws.size - frame.draws.size
            }
            image !== staged.draws[index + shift].image && image.rgba.size <= UPLOAD_BUDGET
        }

    /** The slot array and atlas mask are borrowed for the synchronous submit callback only. */
    fun render(
        frame: MirGraphicsFrame,
        upload: (Int, MirPixels) -> Boolean,
        submit: (IntArray) -> Boolean,
    ): Boolean {
        if (frame.width !in 1..MAX_NATIVE_DIMENSION || frame.height !in 1..MAX_NATIVE_DIMENSION) return false
        val indices = mutableMapOf<MirPixels, Int>()
        for (draw in frame.draws) {
            if (draw.opacity !in 0f..1f || draw.xy.size != 8 || draw.xy.any { !(it * 2f).isFinite() }) return false
            indices[draw.image] = -1
            if (indices.size > slots.size) return false
        }

        // Reserve every cache hit before assigning misses, including hits drawn later in the frame.
        val empty = ArrayDeque<Int>()
        val replaceable = ArrayDeque<Int>()
        for ((slot, image) in slots.withIndex()) {
            when {
                image == null -> empty.addLast(slot)
                image in indices -> indices[image] = slot
                else -> replaceable.addLast(slot)
            }
        }

        var resident = slots.sumOf { it?.rgba?.size ?: 0 }
        var sorted = false
        var remaining = UPLOAD_BUDGET
        for (entry in indices.entries) {
            if (entry.value >= 0) continue
            val image = entry.key
            if (image.width !in 1..MAX_NATIVE_DIMENSION || image.height !in 1..MAX_NATIVE_DIMENSION) return false
            if (image.width.toLong() * image.height * 4 != image.rgba.size.toLong()) return false
            if (image.rgba.size > remaining) return false
            remaining -= image.rgba.size
            resident += image.rgba.size
            val slot = if (replaceable.isNotEmpty() && (empty.isEmpty() || resident > RETENTION_TARGET)) {
                if (!sorted) {
                    replaceable.sortByDescending { slots[it]!!.rgba.size }
                    sorted = true
                }
                replaceable.removeFirst().also { resident -= slots[it]!!.rgba.size }
            } else {
                empty.removeFirst()
            }
            entry.setValue(slot)
        }

        for ((image, slot) in indices) {
            if (slots[slot] === image) continue
            slots[slot] = null
            if (!upload(slot, image)) return false
            slots[slot] = image
        }
        if (drawSlots.size != frame.draws.size) drawSlots = IntArray(frame.draws.size)
        atlasSlots = frame.atlasMask { index, image ->
            val slot = indices.getValue(image)
            drawSlots[index] = slot
            slot
        }
        return submit(drawSlots)
    }

    fun reset() = slots.fill(null)
}
