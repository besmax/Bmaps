/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.PathDetail
import bes.max.mir.ScenePoint
import bes.max.mir.SceneViewport
import bes.max.mir.StyledPath
import kotlin.math.*

/**
 * Reusable screen-width stroke for the textured quad renderer. Prepare on a worker with native
 * bindings. Requires one run, opaque colors, a width of 1–12 px and a solid or vertex paint.
 * Map scalar values into the ramp range before construction. The atlas samples 253 ramp colors.
 * @property path Immutable source with stable identity.
 * @param valueTolerance Maximum simplification error in source measurement units.
 */
class ScreenStroke(val path: StyledPath, valueTolerance: Double = 0.0) {
    private val source = path.geometry
    private val channel = path.selected
    private val detail = PathDetail(source, channel, valueTolerance)
    private val brush = path.style.brush
    private val distance = DoubleArray(source.vertexCount)

    init {
        val xy = source.xy
        for (i in 1 until distance.size) {
            val p = 2 * i
            distance[i] = distance[i-1] + hypot(xy[p] - xy[p-2], xy[p+1] - xy[p-1])
        }
        require(distance.last().isFinite())
    }

    /**
     * Selects detail, projects and clips visible edges including the antialias fringe.
     * Returns null on overflow or if the candidate limit is exceeded. Never returns a prefix.
     * @param viewport Target pose and dimensions.
     * @param tolerancePx Error budget in physical pixels. Zero retains all candidate edges.
     * @param verticalScale Vertical pixels per unit before camera rotation.
     * @param limit Maximum candidate edges to inspect.
     */
    fun project(viewport: SceneViewport, tolerancePx: Double = .35,
                verticalScale: Double = viewport.camera.pixelsPerUnit, limit: Int = 10_000): StrokeProjection? {
        val camera = viewport.camera
        val sx = camera.pixelsPerUnit
        val sy = verticalScale
        require(sy.isFinite() && sy > 0 && tolerancePx.isFinite() && tolerancePx >= 0)
        val halfW = viewport.width * .5
        val halfH = viewport.height * .5
        val radians = (camera.clockwiseDegrees % 360) * PI / 180
        val c = cos(radians)
        val s = sin(radians)
        val margin = brush.radius
        val rx = (abs(c) * (halfW + margin) + abs(s) * (halfH + margin)) / sx
        val ry = (abs(s) * (halfW + margin) + abs(c) * (halfH + margin)) / sy
        if (!(abs(camera.centerX) + rx).isFinite() || !(abs(camera.centerY) + ry).isFinite()) return null
        val indices = detail.edges(ScenePoint(camera.centerX - rx, camera.centerY - ry),
            ScenePoint(camera.centerX + rx, camera.centerY + ry),
            (tolerancePx / max(sx, sy)).coerceAtMost(Double.MAX_VALUE), limit) ?: return null
        fun point(i: Int): ScenePoint? {
            val x = (source.xy[i*2] - camera.centerX) * sx
            val y = (source.xy[i*2+1] - camera.centerY) * sy
            val px = halfW + x*c - y*s
            val py = halfH + x*s + y*c
            return if (px.isFinite() && py.isFinite()) ScenePoint(px, py) else null
        }
        val edges = ArrayList<StrokeEdge>(indices.size / 2)
        for (index in indices.indices step 2) {
            val i = indices[index]
            val j = indices[index+1]
            val a = point(i) ?: return null
            val b = point(j) ?: return null
            val dx = b.x - a.x
            val dy = b.y - a.y
            val length = hypot(dx, dy)
            if (!length.isFinite()) return null
            if (length == 0.0) continue
            var start = 0.0
            var end = 1.0
            fun trim(p: Double, q: Double): Boolean {
                if (p == 0.0) return q >= 0
                if (p < 0) start = max(start, q/p) else end = min(end, q/p)
                return start < end
            }
            if (!trim(-dx, a.x + margin) || !trim(dx, viewport.width + margin - a.x) ||
                !trim(-dy, a.y + margin) || !trim(dy, viewport.height + margin - a.y)) continue
            val va = channel?.vertex(i) ?: 0.0
            val vb = channel?.vertex(j) ?: 0.0
            val missing = va.isNaN() || vb.isNaN()
            val u = brush.coordinate(if (missing) Double.NaN else va)
            val v = brush.coordinate(if (missing) Double.NaN else vb)
            val span = (distance[j] - distance[i]) * sx
            val phase = distance[i] * sx + start * span
            val clipped = (end - start) * length
            if (clipped == 0.0) continue
            if (!phase.isFinite()) return null
            edges.add(StrokeEdge(a.x + dx*start, a.y + dy*start, dx/length, dy/length,
                clipped, u+(v-u)*start, u+(v-u)*end, phase, (end - start) * span))
        }
        return StrokeProjection(brush, edges)
    }
}

internal class StrokeEdge(
    val x: Double, val y: Double, val dx: Double, val dy: Double,
    val length: Double, val start: Double, val end: Double, val phase: Double, val span: Double,
)

/** Clipped segments for one camera. Discard on camera, projection or size changes. */
class StrokeProjection internal constructor(private val brush: StrokeBrush, private val edges: List<StrokeEdge>) {
    /** Number of visible nonzero chords before dash subdivision. */
    val edgeCount: Int get() = edges.size

    private val continuous by lazy { build(edges.size * 3, null, 0.0, 0.0) }

    /**
     * Emits complete strip and round cap quads, or null when the budget is insufficient.
     * Treat returned buffers as read-only. Dash units follow source distance at horizontal scale.
     * The continuous mesh is reused. Animated frames reuse clipped edges and the same atlas.
     * @param limit Available quad count.
     * @param offsetPx Forward dash displacement, or null for a continuous line.
     * @param dashPx Painted distance in pixels before round caps.
     * @param gapPx Unpainted distance in pixels before round caps.
     */
    fun draws(limit: Int, offsetPx: Double? = null, dashPx: Double = 18.0, gapPx: Double = 14.0): List<TexturedQuad>? {
        require(limit >= 0)
        if (offsetPx == null) return if (edgeCount > limit / 3) null else continuous
        require(offsetPx.isFinite() && dashPx >= 1 && gapPx >= 1 && (dashPx + gapPx).isFinite())
        return build(limit, offsetPx, dashPx, gapPx)
    }

    private fun build(limit: Int, offset: Double?, dash: Double, gap: Double): List<TexturedQuad>? {
        val output = ArrayList<TexturedQuad>()
        val period = dash + gap
        for (edge in edges) {
            if (offset == null) {
                append(output, edge, 0.0, edge.length)
                continue
            }
            if (edge.span <= 0.0) return null
            val shift = offset % period
            var begin = (if (shift < 0) shift + period else shift) - edge.phase % period
            if (begin > 0) begin -= period
            while (begin < edge.span) {
                val a = max(0.0, begin)
                val b = min(edge.span, begin + dash)
                if (b > a) {
                    if (limit - output.size < 3) return null
                    append(output, edge, a / edge.span * edge.length, b / edge.span * edge.length)
                }
                if (begin + period <= begin) return null
                begin += period
            }
        }
        return output
    }

    private fun append(output: MutableList<TexturedQuad>, edge: StrokeEdge, start: Double, end: Double) {
        val radius = brush.radius
        val nx = -edge.dy * radius
        val ny = edge.dx * radius
        val ax = edge.x + edge.dx * start
        val ay = edge.y + edge.dy * start
        val bx = edge.x + edge.dx * end
        val by = edge.y + edge.dy * end
        val u = edge.start + (edge.end - edge.start) * (start / edge.length)
        val v = edge.start + (edge.end - edge.start) * (end / edge.length)
        val strip = floatArrayOf((ax-nx).toFloat(), (ay-ny).toFloat(), (bx-nx).toFloat(), (by-ny).toFloat(),
            (bx+nx).toFloat(), (by+ny).toFloat(), (ax+nx).toFloat(), (ay+ny).toFloat())
        output.add(TexturedQuad(brush.image, strip, 1f, brush.strip(u,v)))
        fun cap(x: Double, y: Double, color: Double, sign: Double) {
            val left = x - sign * edge.dx * radius
            val top = y - sign * edge.dy * radius
            val cx = sign * nx
            val cy = sign * ny
            val half = floatArrayOf((left-cx).toFloat(), (top-cy).toFloat(), (x-cx).toFloat(), (y-cy).toFloat(),
                (x+cx).toFloat(), (y+cy).toFloat(), (left+cx).toFloat(), (top+cy).toFloat())
            output.add(TexturedQuad(brush.image, half, 1f, brush.cap(color)))
        }
        cap(ax, ay, u, 1.0)
        cap(bx, by, v, -1.0)
    }
}
