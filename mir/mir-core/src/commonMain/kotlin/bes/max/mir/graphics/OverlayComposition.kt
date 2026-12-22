/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.*
import kotlin.math.roundToInt

/**
 * Immutable pairing of a [frame] with its validated group intervals.
 * @property frame Quads including required coverage textures.
 */
class ComposedFrame internal constructor(val frame: GraphicsFrame, private val words: IntArray,
                                         private val clear: Int? = null, private val screenStart: Int? = null) {
    /** Drops only the optional GPU decoration, keeping the mask and group blend intact. */
    fun withoutDecoration(): ComposedFrame =
        if (words.size >= 5 && words[words.size-5] == -1) ComposedFrame(frame, words.copyOf(words.size-5)) else this

    /** Returns the group records and optional effect parameters for the native bridge. */
    fun packedGroups(): IntArray {
        val color = clear ?: return words.copyOf()
        if (screenStart != null) {
            val header = intArrayOf(words[0], 3, words[2], words[3], words[4], color, screenStart)
            if (words.size == 5) return header
            return header.copyOf(words.size + 2).also { words.copyInto(it, 7, 5) }
        }
        return IntArray(words.size+1).also {
            words.copyInto(it, endIndex = 5)
            it[1] = 2
            it[5] = color
            words.copyInto(it, destinationOffset = 6, startIndex = 5)
        }
    }

    /**
     * Clears the entire perspective or terrain viewport to opaque [argb].
     * For a staged plane, [screenStart] keeps that draw and later overlays in screen pixels.
     */
    fun withSurfaceBackground(argb: Int, screenStart: Int? = null): ComposedFrame {
        require(argb ushr 24 == 255 && (words.firstOrNull() == -4 || words.firstOrNull() == -5))
        require(screenStart == null || words[0] == -4 && screenStart in 0..frame.draws.size)
        return ComposedFrame(frame, words, argb, screenStart)
    }

    /**
     * Appends [overlays] to a staged terrain mesh in screen pixels and clears the viewport to opaque [argb].
     * Overlays draw in list order after the depth pass. The caller projects and filters their anchors.
     * The result shares the original mesh and textures. Check texture residency before submission.
     */
    fun withScreenOverlays(overlays: List<TexturedQuad>, argb: Int): ComposedFrame {
        require(words.firstOrNull() == -5 && screenStart == null && argb ushr 24 == 255)
        require(overlays.size <= 10000 - frame.draws.size)
        if (overlays.isEmpty()) return withSurfaceBackground(argb)
        return ComposedFrame(frame.copy(draws = frame.draws + overlays), words, argb, frame.draws.size)
    }

    /** Stages the original once with [cache], shifting every overlay past newly admitted tiles. */
    fun stage(cache: TextureSlotCache): ComposedFrame {
        require(screenStart == null && words.firstOrNull() != -5) { "Geometry already refers to staged draws" }
        val staged = cache.stageTiles(frame)
        val delta = staged.draws.size - frame.draws.size
        val shifted = words.copyOf()
        for (i in shifted.indices step 5) {
            if (shifted[i] < 0) break
            shifted[i] += delta
            shifted[i+1] += delta
        }
        return ComposedFrame(staged, shifted, clear)
    }
}

/**
 * Isolates up to eight nested [groups] in preorder after the raster suffix starts.
 * Call after vector insertion and before staging. Reuse masks when only the camera changes.
 */
fun GraphicsFrame.composeOverlays(groups: List<OverlayGroup>): ComposedFrame {
    require(groups.size <= 8 && rasterStart in 0..rasterEnd && rasterEnd <= draws.size)
    val words = IntArray(groups.size * 5)
    val stack = ArrayDeque<Int>()
    val output = mutableListOf<TexturedQuad>()
    var cursor = 0
    fun copyUntil(end: Int) {
        while (cursor < end) output.add(draws[cursor++])
    }
    fun close() {
        val i = stack.removeLast()
        val group = groups[i]
        copyUntil(group.end)
        val style = group.composition
        style.mask?.let { output.add(it.quad) }
        words[5*i+1] = output.size
        words[5*i+2] = (style.opacity*255).roundToInt()
        words[5*i+3] = style.blend.ordinal
        words[5*i+4] = if (style.mask == null) 0 else 1
    }
    for ((i, group) in groups.withIndex()) {
        require(group.first >= rasterEnd && group.first >= cursor && group.end <= draws.size)
        while (stack.isNotEmpty() && groups[stack.last()].end <= group.first) close()
        require(stack.isEmpty() || group.end <= groups[stack.last()].end)
        copyUntil(group.first)
        words[5*i] = output.size
        stack.addLast(i)
    }
    while (stack.isNotEmpty()) close()
    copyUntil(draws.size)
    require(output.size <= 10000)
    return ComposedFrame(copy(draws = output), words)
}

/**
 * Isolates [group] and blurs its masked alpha on bgfx using [effect] in viewport pixels.
 * Re-stage [ComposedFrame.withoutDecoration] if the additional targets cannot be allocated.
 */
fun GraphicsFrame.decorateOverlay(group: OverlayGroup, effect: LayerDecoration): ComposedFrame {
    val source = composeOverlays(listOf(group))
    val settings = intArrayOf(-1, effect.radius, effect.colorArgb, effect.dx, effect.dy)
    return ComposedFrame(source.frame, source.packedGroups() + settings)
}
