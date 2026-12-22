/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.terrain

import bes.max.bmaps.core.mapengine.MapPoint
import kotlin.math.*

internal class BuildingShape(
    private val rings: List<List<MapPoint>>,
    private val base: Double,
    private val roof: Double,
) {
    private class Edge(val a: MapPoint, val b: MapPoint) {
        fun spans(y: Double) = (a.y > y) != (b.y > y)
        fun x(y: Double) = a.x+(b.x-a.x)*((y-a.y)/(b.y-a.y))
    }

    fun mesh(field: FieldTerrain, budget: Int): List<TerrainFace> {
        if (base !in 0.0..1500.0 || roof !in 0.0..1500.0 || base >= roof || rings.isEmpty()) return emptyList()
        if (rings.any { it.size < 3 } || rings.sumOf { it.size } > 256) return emptyList()
        val edges = rings.flatMap { ring -> ring.mapIndexed { i, a -> Edge(a, ring[(i+1)%ring.size]) } }
        if (2*edges.size > budget || edges.any { !it.a.isValid || it.a == it.b }) return emptyList()
        val ground = edges.maxOf { field.elevation(it.a.x,it.a.y) }
        fun top(point: MapPoint) = TerrainVertex(point, ground+roof)
        fun bottom(point: MapPoint) = TerrainVertex(point,
            if (base == 0.0) field.elevation(point.x,point.y) else ground+base)
        val faces = mutableListOf<TerrainFace>()
        // Even-odd spans in each horizontal strip leave holes open without introducing walls.
        val levels = edges.map { it.a.y }.distinct().sorted()
        for (i in 1 until levels.size) {
            val y = levels[i-1]
            val end = levels[i]
            val middle = (y+end)*.5
            val cuts = edges.filter { it.spans(middle) }.sortedBy { it.x(middle) }
            if (cuts.size%2 != 0) return emptyList()
            for (j in cuts.indices step 2) {
                val left = cuts[j]
                val right = cuts[j+1]
                fun vertex(edge: Edge, row: Double) = top(MapPoint(edge.x(row).coerceIn(0.0,1.0),row))
                val a = vertex(left,y)
                val b = vertex(right,y)
                val c = vertex(right,end)
                val d = vertex(left,end)
                if (b.point.x > a.point.x) faces.add(TerrainFace(a,b,c,0xfff4dab9.toInt()))
                if (c.point.x > d.point.x) faces.add(TerrainFace(a,c,d,0xfff4dab9.toInt()))
                if (faces.size + edges.size*2 > budget) return emptyList()
            }
        }
        if (faces.isEmpty()) return emptyList()
        for (edge in edges) {
            val a = edge.a
            val b = edge.b
            val dx = b.x-a.x
            val dy = b.y-a.y
            val light = .72 + .24*(dx*.8-dy*.6)/hypot(dx,dy)
            val color = 0xff000000.toInt() or ((236*light).toInt() shl 16) or
                ((206*light).toInt() shl 8) or (175*light).toInt()
            val lower = bottom(a)
            val upper = top(b)
            faces.add(TerrainFace(lower,bottom(b),upper,color))
            faces.add(TerrainFace(lower,upper,top(a),color))
        }
        return faces
    }
}
