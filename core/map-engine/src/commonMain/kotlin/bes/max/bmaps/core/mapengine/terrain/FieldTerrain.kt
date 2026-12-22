/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.terrain

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.camera.CameraSurface
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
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
    private val columns: Int = 37,
    private val rows: Int = 37,
    private val depthMetres: Double = metres,
    val bounds: MapWindow = MapWindow(0.0,0.0,1.0,1.0),
    val hasElevation: Boolean = true,
) : CameraSurface {
    override fun height(point: MapPoint, window: MapWindow, layout: IntSize): Double {
        val width = (bounds.right - bounds.left) * layout.width / (window.right - window.left)
        return elevation((point.x - bounds.left) / (bounds.right - bounds.left),
            (point.y - bounds.top) / (bounds.bottom - bounds.top)) * verticalScale(width, layout.height)
    }

    init {
        require(columns in 2..65 && rows in 2..65 && metres.isFinite() && metres > 0)
        require(depthMetres.isFinite() && depthMetres > 0)
        require(bounds.left >= 0 && bounds.right <= 1 && bounds.left < bounds.right)
        require(bounds.top >= 0 && bounds.bottom <= 1 && bounds.top < bounds.bottom)
        require(heights.size == columns*rows && heights.all { it in -10000f..10000f })
        require(faces.size <= 7000 && (route.isEmpty() || route.size in 2..4096) && route.all { it.isValid })
        require(route.zipWithNext().none { (a,b) -> a.x == b.x && a.y == b.y })
    }

    private val samples = heights.copyOf()
    internal val grid = TerrainGrid(columns, rows, samples)
    internal val buildings = faces.toList()
    internal val flight = route.map {
        FlightPoint(ScenePoint(it.x,it.y), elevation(it.x,it.y) + 8.0)
    }
    val hasRoute get() = flight.isNotEmpty()
    val hasBuildings get() = buildings.isNotEmpty()
    internal val route by lazy { FlightPath(flight) }
    private val relief = ReliefTile(columns, rows, FloatArray((columns+2)*(rows+2)) {
        val x = it%(columns+2)-1
        val y = it/(columns+2)-1
        val i = x.coerceIn(0,columns-1)
        val j = y.coerceIn(0,rows-1)
        val edge = samples[j*columns+i]
        2*edge - samples[(2*j-y)*columns + (2*i-x)]
    }, metres/(columns-1), depthMetres/(rows-1))

    private val peak = maxOf(1.0, samples.max().toDouble() + 8.0,
        buildings.maxOfOrNull { maxOf(it.a.metres, it.b.metres, it.c.metres) } ?: 0.0)

    // Bound the rise across a ribbon radius on either triangle of every grid cell.
    private val rise = (0 until (columns-1)*(rows-1)).maxOf {
        val k = it + it/(columns-1)
        val a = samples[k]
        val b = samples[k+1]
        val c = samples[k+columns]
        val d = samples[k+columns+1]
        fun gradient(x: Float, y: Float) = hypot(x*(columns-1)/metres, y*(rows-1)/depthMetres)
        max(gradient(a-b,b-d), gradient(c-d,a-c))
    }

    internal fun verticalScale(width: Double, height: Int) = min(width/metres, .55*height/peak)

    internal fun ribbonBias(width: Double, scale: Double): Double =
        max(0.0, (6*rise*metres/width - 8)*scale + .5)

    internal fun light(azimuth: Int) = relief.shade(ReliefLight(azimuth.toDouble(), 45.0, .45))

    // Match the northwest to southeast diagonal of the draped mesh.
    internal fun elevation(u: Double, v: Double): Double {
        val x = u.coerceIn(0.0,1.0)*(columns-1)
        val y = v.coerceIn(0.0,1.0)*(rows-1)
        val i = min(x.toInt(),columns-2)
        val j = min(y.toInt(),rows-2)
        val dx = x-i
        val dy = y-j
        val k = j*columns+i
        val middle = samples[k + if (dx >= dy) 1 else columns]
        return samples[k]*(1-max(dx,dy)) + middle*abs(dx-dy) + samples[k+columns+1]*min(dx,dy)
    }
}
