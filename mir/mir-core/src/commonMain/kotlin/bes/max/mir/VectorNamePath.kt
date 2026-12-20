/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.abs
import kotlin.math.floor

/** A road vertex in child-tile coordinates. Both edges can be shared with adjacent fragments. */
data class VectorNamePoint(
    /** Horizontal fraction, increasing to the right. */
    val x: Double,
    /** Vertical fraction, increasing downwards. */
    val y: Double,
)

private data class Contour(val layer: String, val start: Int, val count: Int)

/**
 * Return names for the child rendered by [VectorPaths.renderRgba]. Supply the same ordered [layers]
 * as for decoding. Points have a single owner. Named contours are clipped to each intersected child,
 * including those that do not contain the original anchor. Output is bounded to 64 names and 2048
 * vertices. Ambiguous or oversized contours use only their owned segment.
 */
fun VectorPaths.namesForChild(scale: Int, x: Int, y: Int, layers: List<String>): List<VectorName> {
    require(scale in 1..8 && x in 0 until scale && y in 0 until scale)
    val contours = namedContours(layers)
    val result = mutableListOf<VectorName>()
    var budget = 2048
    for (name in names) {
        if (result.size >= 64) break
        val cx = name.x * scale - x
        val cy = name.y * scale - y
        if (name.dx == 0.0 && name.dy == 0.0) {
            if (cx >= 0 && cx < 1 && cy >= 0 && cy < 1) result.add(name.copy(x = cx, y = cy))
            continue
        }
        val contour = contours[name]
        val points = if (contour != null && contour.count <= 512) {
            List(contour.count) { i ->
                VectorNamePoint(this.x(contour.start+i).toDouble() * scale - x, this.y(contour.start+i).toDouble() * scale - y)
            }
        } else {
            val dx = name.dx * scale / 2
            val dy = name.dy * scale / 2
            listOf(VectorNamePoint(cx-dx, cy-dy), VectorNamePoint(cx+dx, cy+dy))
        }
        for (path in clipRoad(points)) {
            if (result.size >= 64 || path.size > budget) break
            budget -= path.size
            val a = path[0]
            val b = path[1]
            result.add(name.copy(
                x = (a.x+b.x)/2, y = (a.y+b.y)/2, dx = b.x-a.x, dy = b.y-a.y,
                path = path, layer = contour?.layer,
            ))
        }
    }
    return result
}

// The portable path bridge stores one midpoint and a directed delta per named feature.
// Match all four fields within float quantization error in a single traversal of the tile.
private fun VectorPaths.namedContours(layers: List<String>): Map<VectorName, Contour> {
    val roads = names.filter { it.dx != 0.0 || it.dy != 0.0 }
    if (roads.isEmpty()) return emptyMap()
    fun key(x: Double, y: Double) = floor(x * 4096).toInt() * 8192 + floor(y * 4096).toInt()
    val candidates = mutableMapOf<Int, MutableList<VectorName>>()
    for (road in roads) {
        val cell = key(road.x, road.y)
        for (i in -1..1) for (j in -1..1) {
            candidates.getOrPut(cell + i * 8192 + j) { mutableListOf() }.add(road)
        }
    }
    val matches = mutableMapOf<VectorName, Contour>()
    val ambiguous = mutableSetOf<VectorName>()
    var checks = 32768
    forEachPath { layer, polygon, start, count ->
        if (polygon || layer !in layers.indices || checks <= 0) return@forEachPath
        for (i in start+1 until start+count) {
            val ax = x(i-1).toDouble()
            val ay = y(i-1).toDouble()
            val dx = x(i)-ax
            val dy = y(i)-ay
            val mx = ax+dx/2
            val my = ay+dy/2
            val near = candidates[key(mx, my)] ?: continue
            for (name in near) {
                if (--checks <= 0) return@forEachPath
                if (abs(mx-name.x) > 1e-6 || abs(my-name.y) > 1e-6 ||
                    abs(dx-name.dx) > 2e-6 || abs(dy-name.dy) > 2e-6) continue
                val contour = Contour(layers[layer], start, count)
                if (matches.put(name, contour)?.let { it != contour } == true) ambiguous.add(name)
            }
        }
    }
    return if (checks > 0) matches - ambiguous else emptyMap()
}

private fun clipRoad(points: List<VectorNamePoint>): List<List<VectorNamePoint>> {
    val fragments = mutableListOf<List<VectorNamePoint>>()
    var path = mutableListOf<VectorNamePoint>()
    for (i in 1 until points.size) {
        val a = points[i-1]
        val b = points[i]
        if (a == b) continue
        var enter = 0.0
        var leave = 1.0
        fun clip(start: Double, delta: Double): Boolean {
            if (delta == 0.0) return start >= 0 && start < 1
            val t0 = -start / delta
            val t1 = (1-start) / delta
            enter = maxOf(enter, minOf(t0, t1))
            leave = minOf(leave, maxOf(t0, t1))
            return enter < leave
        }
        if (!clip(a.x, b.x-a.x) || !clip(a.y, b.y-a.y)) continue
        fun at(t: Double) = when (t) {
            0.0 -> a
            1.0 -> b
            else -> VectorNamePoint((a.x+(b.x-a.x)*t).coerceIn(0.0,1.0), (a.y+(b.y-a.y)*t).coerceIn(0.0,1.0))
        }
        val first = at(enter)
        val last = at(leave)
        if (first == last) continue
        if (path.lastOrNull() != first) {
            path = mutableListOf(first)
            fragments.add(path)
        }
        path.add(last)
    }
    return fragments
}
