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

/**
 * Opacity of an arriving opaque tile after [elapsedNanos] on the frame clock.
 * Use only for a single opaque layer. Values outside the 120 ms transition
 * clamp to its endpoints. For example, `tileArrivalOpacity(60_000_000L)` returns 0.56.
 */
fun tileArrivalOpacity(elapsedNanos: Long): Float {
    val t = (elapsedNanos / 120_000_000f).coerceIn(0f, 1f)
    return .12f + .88f * t * t * (3f - 2f * t)
}

internal class Presentation(val graphics: GraphicsFrame, val animating: Boolean)
private class Piece(val layer: LayerId, val image: TextureImage, val bounds: SceneBounds, val clip: SceneBounds)

internal class TilePresentation(private val limits: TileLimits) {
    private var starts = mutableMapOf<TextureImage, Long>()
    private var submitted = emptyList<Piece>()
    private var candidate = emptyList<Piece>()
    private var backdrop = emptyList<Piece>()

    fun reset() {
        starts.clear()
        submitted = emptyList()
        candidate = emptyList()
        backdrop = emptyList()
    }

    fun prepare(plan: Plan, work: TileWork): Long {
        val exact = plan.pages.mapNotNull { it.image(work) }.toSet()
        starts.keys.retainAll(exact)
        val visible = plan.pages.sumOf { it.size }
        val assembly = plan.pages.filter { it.cells.size > 1 }.sumOf { it.size }
        val cap = minOf(limits.maxDecodedBytes - assembly, limits.maxUploadBytes, limits.maxVisibleBytes) - visible
        val accepted = mutableSetOf<TextureImage>()
        var extra = 0L
        backdrop = submitted.filter {
            val image = it.image
            when {
                image in exact -> false
                image in accepted -> true
                image.rgba.size > cap - extra || plan.pages.size + accepted.size >= limits.maxImages -> false
                else -> {
                    extra += image.rgba.size
                    accepted += image
                    true
                }
            }
        }
        submitted = submitted.filter { it.image in exact || it.image in accepted }
        return extra
    }

    fun finish(result: TileSubmission) {
        if (result == TileSubmission.ContextLost) reset()
        if (result == TileSubmission.Submitted && candidate.isNotEmpty()) {
            submitted = candidate
            backdrop = emptyList()
        }
        candidate = emptyList()
    }

    fun draw(
        view: SceneViewport, plan: Plan, order: List<TilePlacement>, work: TileWork, time: Long,
    ): Presentation {
        val draws = mutableListOf<TexturedQuad>()
        var spare = limits.maxDraws - plan.pages.sumOf { it.fragments.size }
        val pieces = mutableListOf<Piece>()
        val next = mutableMapOf<TextureImage, Long>()
        val single = order.singleOrNull { it.opacity > 0 }?.opacity == 1f
        var animating = false
        for (p in order) for (page in plan.pages) {
            if (page.layer != p.id) continue
            val image = page.image(work)
            val fade = single && image?.opaque == true
            val alpha = if (fade) {
                val start = starts[image] ?: time
                next[image] = start
                tileArrivalOpacity(time - start)
            } else p.opacity
            if (fade && alpha < 1f) animating = true
            for ((box, clip) in page.fragments) {
                val waiting = image == null && page.cells.none { it.input in work.errors }
                if (waiting || fade && alpha < 1f) {
                    for (old in backdrop) {
                        if (spare == 0) break
                        if (old.layer != page.layer || old.image === image) continue
                        val part = clip.intersection(old.clip) ?: continue
                        draws += quad(view, old.image, old.bounds, part, p.opacity)
                        spare--
                    }
                }
                if (image != null) {
                    draws += quad(view, image, box, clip, alpha)
                    pieces += Piece(page.layer, image, box, clip)
                }
            }
        }
        starts = next
        if (!work.pending && !animating && !work.limited && work.errors.isEmpty())
            candidate = pieces
        return Presentation(GraphicsFrame(view.width, view.height, draws, rasterEnd = draws.size), animating)
    }
}

private fun SceneBounds.intersection(other: SceneBounds): SceneBounds? {
    val l = maxOf(left, other.left)
    val t = maxOf(top, other.top)
    val r = minOf(right, other.right)
    val b = minOf(bottom, other.bottom)
    return if (l < r && t < b) SceneBounds(l, t, r, b) else null
}

private fun quad(view: SceneViewport, image: TextureImage, box: SceneBounds, clip: SceneBounds, alpha: Float): TexturedQuad {
    val xy = FloatArray(8)
    val uv = FloatArray(8)
    for (i in 0..3) {
        val x = if (i == 1 || i == 2) clip.right else clip.left
        val y = if (i >= 2) clip.bottom else clip.top
        val point = view.project(ScenePoint(x, y))
        xy[2*i] = point.x.toFloat()
        xy[2*i+1] = point.y.toFloat()
        uv[2*i] = ((x-box.left)/(box.right-box.left)).toFloat().coerceIn(0f,1f)
        uv[2*i+1] = ((y-box.top)/(box.bottom-box.top)).toFloat().coerceIn(0f,1f)
    }
    return TexturedQuad(image, xy, alpha, uv)
}
