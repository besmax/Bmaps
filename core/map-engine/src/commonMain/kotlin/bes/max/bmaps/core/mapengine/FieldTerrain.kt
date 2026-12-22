/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.mir.ScenePoint
import bes.max.mir.graphics.*
import kotlin.math.*

class TerrainVertex(val point: MapPoint, val metres: Double) {
    init { require(point.isValid && metres in -12000.0..12000.0) }
}

class TerrainFace(val a: TerrainVertex, val b: TerrainVertex, val c: TerrainVertex, val color: Int) {
    init { require(color ushr 24 == 255) }
}

class FieldTerrain(
    internal val metres: Double,
    heights: FloatArray,
    faces: List<TerrainFace>,
    route: List<MapPoint>,
) {
    init {
        require(metres in 100.0..100000.0 && heights.size == 37*37 && heights.all { it in -10000f..10000f })
        require(faces.size <= 7000 && route.size in 2..256 && route.all { it.isValid })
        require(route.zipWithNext().none { (a,b) -> a.x == b.x && a.y == b.y })
    }

    private val samples = heights.copyOf()
    internal val grid = TerrainGrid(37, 37, samples)
    internal val buildings = faces.toList()
    internal val flight = route.map {
        FlightPoint(ScenePoint(it.x,it.y), elevation(it.x,it.y) + 8.0)
    }
    internal val route = FlightPath(flight)
    private val relief = ReliefTile(37, 37, FloatArray(39*39) {
        samples[(it/39-1).coerceIn(0,36)*37 + (it%39-1).coerceIn(0,36)]
    }, metres/36, metres/36)

    internal fun light(azimuth: Int) = relief.shade(ReliefLight(azimuth.toDouble(), 45.0, .45))

    // Match the northwest to southeast diagonal of the draped mesh.
    internal fun elevation(u: Double, v: Double): Double {
        val x = u*36
        val y = v*36
        val i = min(x.toInt(),35)
        val j = min(y.toInt(),35)
        val dx = x-i
        val dy = y-j
        val k = j*37+i
        val middle = samples[k + if (dx >= dy) 1 else 37]
        return samples[k]*(1-max(dx,dy)) + middle*abs(dx-dy) + samples[k+38]*min(dx,dy)
    }
}
