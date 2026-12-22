/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint
import kotlin.math.*

/**
 * Reusable regular height field. NaN samples use the zero datum. Outside the grid the edge extends.
 * @param columns Number of samples across, from 2 to 65.
 * @param rows Number of samples down, from 2 to 65.
 * @param heights Row-major heights in caller units, copied at construction.
 */
class TerrainGrid(private val columns: Int, private val rows: Int, heights: FloatArray) {
    init {
        require(columns in 2..65 && rows in 2..65 && heights.size == columns * rows)
        require(heights.none { it.isInfinite() })
    }
    private val samples = FloatArray(heights.size) { heights[it].takeUnless(Float::isNaN) ?: 0f }

    /** Bilinear height at normalized [u] and [v], clamped to the field. */
    fun sample(u: Double, v: Double): Double = interpolate(u, v) { samples[it].toDouble() }

    private inline fun interpolate(u: Double, v: Double, value: (Int) -> Double): Double {
        require(u.isFinite() && v.isFinite())
        val x = u.coerceIn(0.0, 1.0) * (columns - 1)
        val y = v.coerceIn(0.0, 1.0) * (rows - 1)
        val i = min(x.toInt(), columns - 2)
        val j = min(y.toInt(), rows - 2)
        val k = j * columns + i
        val top = value(k) * (1 - (x-i)) + value(k+1) * (x-i)
        val bottom = value(k+columns) * (1 - (x-i)) + value(k+columns+1) * (x-i)
        return top * (1 - (y-j)) + bottom * (y-j)
    }

    /**
     * Drapes an already staged axis-aligned raster [frame] in [view]. The field spans [start] to
     * [end] in pre-tilt pixels. [scale] converts one height unit to pixels. Returns null when the
     * geometry or projection cannot be represented within the transient budget.
     */
    fun drape(frame: GraphicsFrame, view: PerspectiveView, start: ScenePoint, end: ScenePoint,
              scale: Double): TerrainSurface? = drape(frame, view, start, end, scale, null)

    /**
     * Drapes [frame] in [view] between [start] and [end] with [scale] pixels per height unit.
     * [light] supplies one grayscale texel per grid sample, for example from [ReliefTile.shade].
     * The red channel modulates RGB. Zero alpha denotes missing light and preserves full brightness.
     * A null light leaves the imagery unchanged. Returns null on the same limits as unlit draping.
     */
    fun drape(frame: GraphicsFrame, view: PerspectiveView, start: ScenePoint, end: ScenePoint,
              scale: Double, light: TextureImage?): TerrainSurface? {
        require(light == null || light.width == columns && light.height == rows && light.rgba.size == columns*rows*4)
        require(frame.width == view.width && frame.height == view.height)
        val w = end.x - start.x
        val h = end.y - start.y
        require(w > 0 && h > 0 && w.isFinite() && h.isFinite() && scale.isFinite() && scale > 0)
        if (frame.draws.size !in 1..512 || frame.draws.any { !it.rectangular() }) return null
        // Every tile, including retained parents, splits at every shared edge.
        fun cuts(axis: Int, count: Int, origin: Double, span: Double) = buildSet {
            for (i in 0 until count) add((origin + span * i / (count-1)).toFloat())
            for (draw in frame.draws) {
                add(draw.xy[axis])
                add(draw.xy[axis+4])
            }
        }.sorted()
        val xs = cuts(0, columns, start.x, w)
        val ys = cuts(1, rows, start.y, h)
        val cells = frame.draws.sumOf {
            (xs.binarySearch(it.xy[4]) - xs.binarySearch(it.xy[0])) *
                (ys.binarySearch(it.xy[5]) - ys.binarySearch(it.xy[1]))
        }
        if (cells !in 1..8192) return null
        val mesh = TerrainMesh(view, cells * 6)
        for ((index, draw) in frame.draws.withIndex()) {
            val p = draw.xy
            val uv = draw.uv
            fun corner(i: Int, j: Int) {
                val x = xs[i]
                val y = ys[j]
                val gx = (x-start.x)/w
                val gy = (y-start.y)/h
                val z = sample(gx, gy) * scale
                val intensity = if (light == null) 255 else interpolate(gx, gy) {
                    if (light.rgba[4*it+3] == 0.toByte()) 255.0 else (light.rgba[4*it].toInt() and 255).toDouble()
                }.roundToInt()
                val u = (x-p[0])/(p[4]-p[0])
                val v = (y-p[1])/(p[5]-p[1])
                mesh.vertex(index, x, y, z.toFloat(),
                    if (uv == null) u else uv[0]*(1-u)+uv[4]*u,
                    if (uv == null) v else uv[1]*(1-v)+uv[5]*v,
                    0xff000000.toInt() or (intensity * 0x010101))
            }
            for (j in ys.binarySearch(p[1]) until ys.binarySearch(p[5])) {
                for (i in xs.binarySearch(p[0]) until xs.binarySearch(p[4])) {
                    corner(i,j)
                    corner(i+1,j)
                    corner(i+1,j+1)
                    corner(i,j)
                    corner(i+1,j+1)
                    corner(i,j+1)
                }
            }
        }
        return mesh.finish(frame)
    }
}

private fun TexturedQuad.rectangular(): Boolean {
    fun rectangle(p: FloatArray) = p.size == 8 && p[0] == p[6] && p[1] == p[3] && p[2] == p[4] && p[5] == p[7]
    return rectangle(xy) && xy.all { abs(it) <= 16777216 } && xy[0] < xy[4] && xy[1] < xy[5] &&
        (uv == null || rectangle(uv) && uv.all { it in 0f..1f })
}

internal class TerrainMesh(private val view: PerspectiveView, vertices: Int) {
    private val words = IntArray(5 + vertices * 7)
    private var cursor = 5
    private var valid = true

    init {
        intArrayOf(-5, 1, view.pitch, view.width, view.height).copyInto(words)
    }

    fun vertex(draw: Int, x: Float, y: Float, z: Float, u: Float, v: Float, color: Int) {
        if (!(abs(z) <= 16777216f)) valid = false
        words[cursor++] = draw
        words[cursor++] = x.toBits()
        words[cursor++] = y.toBits()
        words[cursor++] = z.toBits()
        words[cursor++] = u.coerceIn(0f,1f).toBits()
        words[cursor++] = v.coerceIn(0f,1f).toBits()
        words[cursor++] = color
    }

    fun finish(frame: GraphicsFrame): TerrainSurface? =
        if (!valid) null else TerrainSurface(view, frame, words)
}

/** A single immutable draped raster submission with its matching terrain query. */
class TerrainSurface internal constructor(private val view: PerspectiveView, frame: GraphicsFrame,
                                          private val words: IntArray) {
    /** Submit directly with the staged slots. Keep this surface only after successful submission. */
    val composition = ComposedFrame(frame, words)

    /** Adds [geometry] to this surface. Returns null when the texture or vertex budget is exhausted. */
    fun decorate(geometry: SurfaceGeometry.() -> Unit): ComposedFrame? =
        SurfaceGeometry(composition.frame, words).apply(geometry).finish()

    /** Finds the nearest terrain triangle under [screen], returning its pre-tilt pixel location. */
    fun pick(screen: ScenePoint): ScenePoint? {
        return intersect(screen)?.first
    }

    /** Resolves [from] and [to] on the same elevation plane under the old gesture centroid. */
    fun anchors(from: ScenePoint, to: ScenePoint): Pair<ScenePoint, ScenePoint>? {
        val (point, elevation) = intersect(from) ?: return null
        return point to (view.ground(to, elevation) ?: return null)
    }

    private fun intersect(screen: ScenePoint): Pair<ScenePoint, Double>? {
        val ray = view.ray(screen)
        var best = Double.POSITIVE_INFINITY
        var result: ScenePoint? = null
        for (i in 5 until words.size step 21) {
            fun value(j: Int) = Float.fromBits(words[i+j]).toDouble()
            val x = value(1)
            val y = value(2)
            val z = value(3)
            val w = value(8)-x
            val h = value(16)-y
            val upper = value(9) == y
            val sx = (if (upper) value(10)-z else value(10)-value(17)) / w
            val sy = (if (upper) value(17)-value(10) else value(17)-z) / h
            val hit = (z - ray.z + sx*(ray.x-x) + sy*(ray.y-y)) / (ray.dz - sx*ray.dx - sy*ray.dy)
            if (hit !in .0625..4.0 || hit >= best) continue
            val point = ScenePoint(ray.x + hit*ray.dx, ray.y + hit*ray.dy)
            val u = (point.x-x)/w
            val v = (point.y-y)/h
            if (u !in -1e-7..1.0000001 || v !in -1e-7..1.0000001) continue
            if (if (upper) v > u+1e-7 else u > v+1e-7) continue
            best = hit
            result = point
        }
        return result?.let { it to (ray.z + best*ray.dz) }
    }
}
