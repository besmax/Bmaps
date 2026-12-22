/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint

/** One vertex on a sampled footprint or roof. */
class RingVertex internal constructor(
    /** Position on the world plane. */
    val point: ScenePoint,
    /** Vertical coordinate in caller units. */
    val height: Double,
)

/** One complete triangle of an extrusion. */
class RingFace internal constructor(
    /** First corner. */
    val a: RingVertex,
    /** Second corner. */
    val b: RingVertex,
    /** Third corner. */
    val c: RingVertex,
    /** True for a horizontal top face, false for a wall. */
    val roof: Boolean,
)

private class RingEdge(val a: ScenePoint, val b: ScenePoint) {
    fun spans(start: Double, end: Double) = minOf(a.y, b.y) <= start && maxOf(a.y, b.y) >= end
    fun x(y: Double) = (a.x + (b.x - a.x) * ((y - a.y) / (b.y - a.y))).coerceIn(minOf(a.x, b.x), maxOf(a.x, b.x))
}

/**
 * Extrude simple, nonintersecting [rings] using even-odd fill and up to 256 total vertices.
 * Supply each ring without a repeated closing point. [base] and [roof] are offsets above the
 * highest sampled [elevation]. A zero base follows terrain. Return no faces if the complete
 * shape exceeds [budget] triangles. Coordinates and heights use caller units.
 * Wall orientation follows input order. For back-face culling use counterclockwise outer
 * rings and clockwise holes in a Cartesian plane with positive y upwards.
 */
fun extrudeRings(
    rings: List<List<ScenePoint>>, base: Double, roof: Double, budget: Int,
    elevation: (ScenePoint) -> Double,
): List<RingFace> {
    if (!base.isFinite() || !roof.isFinite() || base < 0 || base >= roof || rings.isEmpty()) return emptyList()
    if (rings.size > 85 || rings.any { it.size !in 3..256 } || rings.sumOf { it.size } > 256) return emptyList()
    val edges = rings.flatMap { ring -> ring.mapIndexed { i, a -> RingEdge(a, ring[(i+1)%ring.size]) } }
    if (2*edges.size > budget || edges.any {
            it.a == it.b || !(it.a.x - it.b.x).isFinite() || !(it.a.y - it.b.y).isFinite()
        }) return emptyList()
    val ground = edges.maxOf { elevation(it.a) }
    fun top(point: ScenePoint) = RingVertex(point, ground+roof)
    fun bottom(point: ScenePoint) = RingVertex(point,
        if (base == 0.0) elevation(point) else ground+base)
    val faces = mutableListOf<RingFace>()
    // Even-odd spans in each horizontal strip leave holes open without introducing walls.
    val levels = edges.map { it.a.y }.distinct().sorted()
    for (i in 1 until levels.size) {
        val y = levels[i-1]
        val end = levels[i]
        val cuts = edges.filter { it.spans(y, end) }.sortedBy { it.x(y) * .5 + it.x(end) * .5 }
        if (cuts.size%2 != 0) return emptyList()
        for (j in cuts.indices step 2) {
            val left = cuts[j]
            val right = cuts[j+1]
            fun vertex(edge: RingEdge, row: Double) = top(ScenePoint(edge.x(row), row))
            val a = vertex(left,y)
            val b = vertex(right,y)
            val c = vertex(right,end)
            val d = vertex(left,end)
            if (b.point.x > a.point.x) faces.add(RingFace(a,b,c,true))
            if (c.point.x > d.point.x) faces.add(RingFace(a,c,d,true))
            if (faces.size + edges.size*2 > budget) return emptyList()
        }
    }
    if (faces.isEmpty()) return emptyList()
    for (edge in edges) {
        val a = edge.a
        val b = edge.b

        val lower = bottom(a)
        val upper = top(b)
        faces.add(RingFace(lower, bottom(b), upper, false))
        faces.add(RingFace(lower, upper, top(a), false))
    }
    return faces.takeIf { list -> list.all { it.a.height.isFinite() && it.b.height.isFinite() && it.c.height.isFinite() } }.orEmpty()
}
