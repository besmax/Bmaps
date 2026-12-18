/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/** One displayed fragment. The three screen corners describe the full source tile before clipping. */
data class VectorPlacement(
    /** Evaluated passes used to draw this fragment. */
    val drawing: VectorDrawing,
    /** Screen x of the source tile's top left corner, in pixels. */
    val originX: Double,
    /** Screen y of the source tile's top left corner, in pixels. */
    val originY: Double,
    /** Screen x of the top right corner, in pixels. */
    val rightX: Double,
    /** Screen y of the top right corner, in pixels. */
    val rightY: Double,
    /** Screen x of the bottom left corner, in pixels. */
    val bottomX: Double,
    /** Screen y of the bottom left corner, in pixels. */
    val bottomY: Double,
    /** Inclusive left edge in normalized source coordinates. */
    val left: Double = 0.0,
    /** Inclusive top edge in normalized source coordinates. */
    val top: Double = 0.0,
    /** Exclusive right edge in normalized source coordinates. */
    val right: Double = 1.0,
    /** Exclusive bottom edge in normalized source coordinates. */
    val bottom: Double = 1.0,
    /** Number of 512-pixel children along each source axis, from 1 through 8. */
    val scale: Int = 1,
) {
    private val ux = rightX - originX
    private val uy = rightY - originY
    private val vx = bottomX - originX
    private val vy = bottomY - originY
    private val determinant = ux * vy - uy * vx

    internal fun isValid(): Boolean =
        determinant.isFinite() && determinant != 0.0 && scale in 1..8 &&
            left >= 0.0 && left < right && right <= 1.0 &&
            top >= 0.0 && top < bottom && bottom <= 1.0

    internal fun collectHits(x: Double, y: Double, layers: Set<String>?, hits: MutableSet<VectorFeature>) {
        val dx = x - originX
        val dy = y - originY
        val u = (dx * vy - dy * vx) / determinant
        val v = (dy * ux - dx * uy) / determinant
        if (!(u >= left && u < right && v >= top && v < bottom)) return

        for (pass in drawing.passes.asReversed()) {
            if (layers != null && pass.paint.layer !in layers) continue
            // VectorPaths encodes stroke widths in thousandths of a child pixel.
            val radius = pass.paint.width?.let { (it * 1000 + 0.5).toInt() / (2000.0 * 512 * scale) }
            for (feature in pass.features.asReversed()) {
                if (feature in hits) continue
                val hit = when (feature.kind) {
                    VectorKind.POLYGON -> radius == null && feature.containsFill(u, v)
                    VectorKind.LINE -> radius != null && feature.containsStroke(u, v, radius)
                    VectorKind.POINT -> false
                }
                if (hit) hits.add(feature)
            }
        }
    }
}

/** Keeps the latest confirmed vector frame for point queries. Call from one renderer owner thread. */
class VectorPresentation {
    private var currentFrame = 0L
    private var displayed = emptyList<VectorPlacement>()

    /**
     * Snapshot [fragments] in back-to-front order for a strictly increasing positive [frame].
     * An empty list clears displayed features. Stale frames, singular or nonfinite transforms,
     * invalid child scales and empty or out-of-tile clips return false and preserve the last frame.
     */
    fun present(frame: Long, fragments: List<VectorPlacement>): Boolean {
        if (frame <= currentFrame || fragments.any { !it.isValid() }) return false
        displayed = fragments.toList()
        currentFrame = frame
        return true
    }

    /**
     * Return painted fills and strokes under screen pixel coordinates [x], [y], topmost first.
     * Each source feature appears once at its highest matching pass, even when its ID is absent.
     * Pass null for all source [layers]. A different [frame] or a nonfinite point returns no hits.
     */
    fun query(frame: Long, x: Double, y: Double, layers: Set<String>? = null): List<VectorFeature> {
        if (frame != currentFrame || !x.isFinite() || !y.isFinite()) return emptyList()
        val hits = linkedSetOf<VectorFeature>()
        for (fragment in displayed.asReversed()) fragment.collectHits(x, y, layers, hits)
        return hits.toList()
    }
}

private fun VectorFeature.containsFill(u: Double, v: Double): Boolean {
    var winding = 0
    forEachPath { start, count ->
        var ax = x(start + count - 1).toDouble()
        var ay = y(start + count - 1).toDouble()
        for (index in start until start + count) {
            val bx = x(index).toDouble()
            val by = y(index).toDouble()
            if ((ay > v) != (by > v)) {
                val crossing = ax + (v - ay) * (bx - ax) / (by - ay)
                if (crossing > u) winding += if (by > ay) 1 else -1
            }
            ax = bx
            ay = by
        }
    }
    return winding != 0
}

private fun VectorFeature.containsStroke(u: Double, v: Double, radius: Double): Boolean {
    var hit = false
    forEachPath { start, count ->
        if (hit) return@forEachPath
        var ax = x(start).toDouble()
        var ay = y(start).toDouble()
        for (index in start + 1 until start + count) {
            val bx = x(index).toDouble()
            val by = y(index).toDouble()
            val dx = bx - ax
            val dy = by - ay
            val lengthSquared = dx * dx + dy * dy
            // Clamping the nearest point to the segment includes round caps and joins.
            val t = if (lengthSquared == 0.0) 0.0 else
                (((u - ax) * dx + (v - ay) * dy) / lengthSquared).coerceIn(0.0, 1.0)
            val du = u - ax - t * dx
            val dv = v - ay - t * dy
            if (du * du + dv * dv <= radius * radius) {
                hit = true
                break
            }
            ax = bx
            ay = by
        }
    }
    return hit
}
