/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.terrain

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.mir.ScenePoint
import bes.max.mir.graphics.RingVertex
import bes.max.mir.graphics.extrudeRings
import kotlin.math.hypot

internal class BuildingShape(
    private val rings: List<List<MapPoint>>,
    private val base: Double,
    private val roof: Double,
) {
    fun mesh(field: FieldTerrain, budget: Int): List<TerrainFace> {
        if (base !in 0.0..1500.0 || roof !in 0.0..1500.0 || base >= roof || rings.isEmpty()) return emptyList()
        if (rings.any { it.size < 3 } || rings.sumOf { it.size } > 256) return emptyList()
        if (rings.any { ring -> ring.any { !it.isValid } }) return emptyList()
        val footprint = rings.map { ring -> ring.map { ScenePoint(it.x, it.y) } }
        val mesh = extrudeRings(footprint, base, roof, budget) { field.elevation(it.x, it.y) }
        fun RingVertex.vertex() = TerrainVertex(MapPoint(point.x, point.y), height)
        return mesh.map { face ->
            val color = if (face.roof) 0xfff4dab9.toInt() else wallColor(face.a.point, face.b.point)
            TerrainFace(face.a.vertex(), face.b.vertex(), face.c.vertex(), color)
        }
    }

    private fun wallColor(a: ScenePoint, b: ScenePoint): Int {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val light = .72 + .24 * (dx * .8 - dy * .6) / hypot(dx, dy)
        return 0xff000000.toInt() or ((236 * light).toInt() shl 16) or
            ((206 * light).toInt() shl 8) or (175 * light).toInt()
    }
}
