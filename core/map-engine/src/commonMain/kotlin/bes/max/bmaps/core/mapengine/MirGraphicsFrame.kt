/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

internal data class MirGraphicsFrame(val width: Int, val height: Int, val draws: List<MirGraphicsQuad>)

/** Physical pixel coordinates in clockwise order, starting at the top left. */
internal data class MirGraphicsQuad(val image: MirPixels, val xy: FloatArray, val opacity: Float)

/** Premultiplied RGBA8. Each instance identifies one immutable image for native uploads. */
internal class MirPixels(val width: Int, val height: Int, val rgba: ByteArray)

private const val SLOT_COUNT = 64
private const val UPLOAD_BUDGET = 8 * 1024 * 1024
// Leave room for the visible frame and textures awaiting destruction in the native queue.
private const val RETENTION_TARGET = 32 * 1024 * 1024
private const val MAX_NATIVE_DIMENSION = 65535

internal class MirSlotCache {
    private val slots = arrayOfNulls<MirPixels>(SLOT_COUNT)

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
        return submit(IntArray(frame.draws.size) { indices.getValue(frame.draws[it].image) })
    }

    fun reset() = slots.fill(null)
}
