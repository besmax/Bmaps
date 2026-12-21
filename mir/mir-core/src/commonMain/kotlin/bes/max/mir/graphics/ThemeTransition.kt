/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import kotlin.math.roundToInt

/**
 * One theme without shared interaction overlays.
 * @property frame All theme-specific draws in paint order.
 * @property alignment Shared identity for equal camera, viewport, coverage and clock.
 * @property complete True when the output covers the intended area without pending holes.
 */
class ThemeOutput(val frame: GraphicsFrame, val alignment: Any, val complete: Boolean = true)

/**
 * Stages [current] and [replacement] with one upload and residency budget. Supply [progress]
 * in 0..1 from one clock. Reversing it preserves the same pair and interaction owner.
 * [overlays] appear once above the result. Submit directly without a second staging pass.
 * Incompatible or over-budget pairs keep the current output until a complete switch fits.
 */
fun TextureSlotCache.stageTransition(
    current: ThemeOutput, replacement: ThemeOutput, progress: Double, overlays: List<TexturedQuad> = emptyList(),
): ComposedFrame {
    require(progress in 0.0..1.0 && current.complete)
    val a = current.frame
    val b = replacement.frame
    fun single(source: GraphicsFrame): ComposedFrame =
        ComposedFrame(stageTiles(source.copy(draws = source.draws + overlays)), intArrayOf())
    val weight = (progress*255).roundToInt()
    if (weight == 0 || !replacement.complete || current.alignment !== replacement.alignment ||
        a.width != b.width || a.height != b.height) return single(a)
    if (weight == 255) {
        val result = single(b)
        return if (fits(result.frame)) result else single(a)
    }
    val width = (a.width.toLong()+63)/64*64
    val height = (a.height.toLong()+63)/64*64
    if (width*height*8 > 64*1024*1024) return single(a)
    val old = stageTiles(a).draws
    val next = stageTiles(b).draws
    val end = old.size + next.size
    // Only substitute textures after concatenation. Per-theme staging already placed outgoing coverage.
    val staged = selectPages(GraphicsFrame(a.width, a.height, old + next + overlays, rasterEnd = end))
    if (!fits(staged)) return single(a)
    return ComposedFrame(staged, intArrayOf(0, old.size, 255-weight, 3, 0, old.size, end, weight, 4, 0))
}
