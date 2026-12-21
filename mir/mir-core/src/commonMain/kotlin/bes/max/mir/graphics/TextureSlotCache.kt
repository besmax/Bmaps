/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

private const val MAX_QUADS = 10_000
private const val SLOT_COUNT = 64
private const val UPLOAD_BUDGET = 8 * 1024 * 1024
// Leave room for the visible frame and textures awaiting destruction in the native queue.
private const val RETENTION_TARGET = 32 * 1024 * 1024
private const val MAX_NATIVE_DIMENSION = 65535

/**
 * Tracks the 64 texture slots of one graphics context by [TextureImage] identity.
 * Use on the context's owner thread without reentrant calls. Keep the cache across resizes
 * while textures survive and [reset] it whenever the context loses its textures.
 */
class TextureSlotCache {
    private val slots = arrayOfNulls<TextureImage>(SLOT_COUNT)
    private var drawSlots = IntArray(0)

    /** During submission, bit n is set when slot n holds a full atlas used by this frame. */
    var atlasSlots: Long = 0L
        private set

    /**
     * Selects previews to fit new uploads into 8 MiB, then inserts resident outgoing draws
     * and an affordable backdrop around the raster range. Leaves the original [frame] untouched.
     * Supply a valid raster range within the draw list. If mandatory draws still exceed the
     * limits, [render] rejects the submission. Stage the original again when [canAdvance] is true.
     */
    fun stage(frame: GraphicsFrame): GraphicsFrame = stage(frame, partial = false)

    /**
     * Stages [frame] like [stage], admitting independent opaque backdrop tiles in draw order.
     * Skips a tile that cannot fit the remaining upload, image or draw budget and continues
     * with later tiles. A backdrop with any translucent draw keeps atomic admission.
     * Pass the original frame and the result to [canAdvance] after a successful [render].
     */
    fun stageTiles(frame: GraphicsFrame): GraphicsFrame = stage(frame, partial = true)

    private fun stage(frame: GraphicsFrame, partial: Boolean): GraphicsFrame {
        val faded = fade(selectPages(frame))
        if (frame.backdrop.isEmpty() || faded.draws.size >= MAX_QUADS) return faded
        val independent = partial && frame.backdrop.all { it.opacity == 1f && it.image.opaque }
        val resident = slots.filterNotNullTo(mutableSetOf())
        val images = faded.draws.mapTo(mutableSetOf()) { it.image }
        fun cost(image: TextureImage) = if (image in resident) 0L else image.rgba.size.toLong()
        var bytes = UPLOAD_BUDGET - images.sumOf(::cost)
        val accepted = mutableListOf<TexturedQuad>()
        for (draw in frame.backdrop) {
            if (faded.draws.size + accepted.size >= MAX_QUADS) {
                if (!independent) return faded
                break
            }
            if (draw.image !in images) {
                val charge = cost(draw.image)
                if (images.size >= SLOT_COUNT || charge > bytes) {
                    if (!independent) return faded
                    continue
                }
                images.add(draw.image)
                bytes -= charge
            }
            accepted.add(draw)
        }
        if (accepted.isEmpty()) return faded
        return faded.copy(
            draws = faded.draws.toMutableList().apply { addAll(frame.rasterStart, accepted) },
            rasterStart = frame.rasterStart + accepted.size,
            rasterEnd = frame.rasterEnd + accepted.size,
        )
    }

    private fun fade(frame: GraphicsFrame): GraphicsFrame {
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

    /** Checks draw, slot and upload budgets for an already staged [frame] without changing residency. */
    fun fits(frame: GraphicsFrame): Boolean {
        if (frame.draws.size > MAX_QUADS) return false
        val unique = frame.draws.mapTo(mutableSetOf()) { it.image }
        return unique.size <= SLOT_COUNT &&
            unique.sumOf { if (it in slots) 0L else it.rgba.size.toLong() } <= UPLOAD_BUDGET
    }

    internal fun selectPages(frame: GraphicsFrame): GraphicsFrame {
        if (frame.draws.none { it.image.preview != null }) return frame
        val resident = slots.filterNotNullTo(mutableSetOf())
        val pending = frame.draws.mapTo(mutableSetOf()) { it.image } - resident
        val choices = pending.associateWith { it.preview ?: it }.toMutableMap()
        fun cost(image: TextureImage) = if (image in resident) 0 else image.rgba.size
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

    /**
     * After a successful [render], returns whether a preview can be refined on another submission.
     * Pass the original [frame] and the corresponding [staged] result of [stage].
     */
    fun canAdvance(frame: GraphicsFrame, staged: GraphicsFrame): Boolean =
        frame !== staged && frame.draws.indices.any { index ->
            val image = frame.draws[index].image
            val shift = when {
                index < frame.rasterStart -> 0
                index < frame.rasterEnd -> staged.rasterStart - frame.rasterStart
                else -> staged.draws.size - frame.draws.size
            }
            image !== staged.draws[index + shift].image && image.rgba.size <= UPLOAD_BUDGET
        }

    /**
     * Validates [frame], calls [upload] once per missing image with its assigned slot (0–63),
     * then calls [submit] with one slot per draw in order. Both callbacks run synchronously.
     * The array and [atlasSlots] are borrowed only during [submit]. Do not modify the array.
     *
     * Returns false before uploading for invalid geometry, dimensions, pixel counts or excess
     * draws, slots or new bytes (8 MiB). A false callback stops rendering and returns false.
     * Successful uploads remain cached even if a later callback fails. Exceptions propagate.
     */
    fun render(
        frame: GraphicsFrame,
        upload: (Int, TextureImage) -> Boolean,
        submit: (IntArray) -> Boolean,
    ): Boolean {
        if (frame.width !in 1..MAX_NATIVE_DIMENSION || frame.height !in 1..MAX_NATIVE_DIMENSION) return false
        if (frame.draws.size > MAX_QUADS) return false
        val indices = mutableMapOf<TextureImage, Int>()
        for (draw in frame.draws) {
            if (draw.opacity !in 0f..1f || draw.xy.size != 8 || draw.xy.any { !(it * 2f).isFinite() }) return false
            draw.uv?.let { uv ->
                if (uv.size != 8 || uv.any { it !in 0f..1f } || draw.image.quadrantAtlas) return false
            }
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
            if (image.quadrantAtlas && (image.width % 2 != 0 || image.height % 2 != 0)) return false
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
        var mask = 0L
        for (index in frame.draws.indices) {
            val image = frame.draws[index].image
            val slot = indices.getValue(image)
            drawSlots[index] = slot
            if (image.quadrantAtlas) mask = mask or (1L shl slot)
        }
        atlasSlots = mask
        return submit(drawSlots)
    }

    /** Forgets resident images after resource loss. The host owns and releases the GPU textures. */
    fun reset() {
        slots.fill(null)
    }
}
