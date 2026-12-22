/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.terrain

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.camera.point
import bes.max.mir.*
import bes.max.mir.graphics.*
import kotlin.math.*

internal class TerrainPreview(area: MapWindow, window: MapWindow, private val view: PerspectiveView,
    private val field: FieldTerrain? = null, private val lighting: TextureImage? = null) {
    private val left = (area.left-window.left) * view.width / (window.right-window.left)
    private val top = (area.top-window.top) * view.height / (window.bottom-window.top)
    private val width = (area.right-area.left) * view.width / (window.right-window.left)
    private val height = (area.bottom-area.top) * view.height / (window.bottom-window.top)
    private val scale = field?.verticalScale(width, view.height) ?: min(width, height).coerceAtMost(view.height.toDouble())
    private fun point(u: Double, v: Double) = ScenePoint(left + u*width, top + v*height)

    fun surface(frame: MirGraphicsFrame): TerrainSurface? {
        if (scale <= 0 || !scale.isFinite()) return null
        if (!left.isFinite() || !top.isFinite() || !(left+width > left && top+height > top)) return null
        if (!(left+width).isFinite() || !(top+height).isFinite()) return null
        if (width < .01 || height < .01 || abs(left)+width > 16777216 || abs(top)+height > 16777216) return null
        return (field?.grid ?: grid).drape(frame, view, point(0.0,0.0), point(1.0,1.0), scale, lighting)
    }

    fun flight(terrain: TerrainSurface): ComposedFrame? {
        val bias = field?.ribbonBias(width, scale) ?: 0.0
        val path = FlightPath((field?.flight ?: samples).map {
            FlightPoint(point(it.point.x,it.point.y), it.height?.let { z -> z*scale + bias })
        })
        return terrain.decorate {
            track(path, 12.0, if (field == null) 0xffffb41f.toInt() else 0xffc62059.toInt())
        }
    }

    fun city(terrain: TerrainSurface, faces: List<TerrainFace> = emptyList()) = terrain.decorate {
        if (field != null) {
            fun project(v: TerrainVertex) = point(v.point.x, v.point.y)
            for (face in faces.ifEmpty { field.buildings }) {
                triangle(project(face.a), face.a.metres*scale, project(face.b), face.b.metres*scale,
                    project(face.c), face.c.metres*scale, face.color)
            }
            return@decorate
        }
        for (row in 0..3) for (column in 0..4) {
            val x = .32 + .078*column
            val y = .4 + .072*row
            val w = .045
            val h = .038
            val footprint = listOf(point(x,y), point(x+w,y), point(x+w,y+h), point(x,y+h))
            val ground = grid.sample(x+w*.5,y+h*.5)
            val roof = ground + .055 + .023*((row+column*3)%4)
            val tint = if ((row+column)%3 == 0) 0xffe6aa73 else 0xffede9da
            extrude(footprint, 0.0, roof*scale, tint.toInt())
        }
    }

    private companion object {
        val grid = TerrainGrid(25,25,FloatArray(625) {
            val x = it%25 / 24.0
            val y = it/25 / 24.0
            val ridge = .12*exp(-48*((x-.32).pow(2)+(y-.36).pow(2))) +
                .09*exp(-54*((x-.72).pow(2)+(y-.6).pow(2)))
            if (it == 194) Float.NaN else (ridge*sin(PI*x)*sin(PI*y)).toFloat()
        })
    }
}

private val samples = listOf(
    FlightPoint(ScenePoint(.16,.68), .035),
    FlightPoint(ScenePoint(.26,.46), .135),
    FlightPoint(ScenePoint(.31,.32), .155),
    FlightPoint(ScenePoint(.48,.53)),
    FlightPoint(ScenePoint(.52,.38), .095),
    FlightPoint(ScenePoint(.68,.56), .14),
    FlightPoint(ScenePoint(.84,.34), .055),
)
private val route = FlightPath(samples)

fun previewFlightPose(area: MapWindow, initialScale: Double, progress: Double, field: FieldTerrain? = null): MapViewport {
    if (field?.hasRoute == false) return MapViewport(
        MapPoint((area.left + area.right) / 2, (area.top + area.bottom) / 2), initialScale,
    )
    val sample = (field?.route ?: route).camera(progress)
    val x = area.left + sample.point.x*(area.right-area.left)
    val y = area.top + sample.point.y*(area.bottom-area.top)
    val height = checkNotNull(sample.height) / (field?.metres ?: 1.0)
    val zoom = initialScale * 2.2 / (1 + 3*height).coerceAtLeast(.5)
    return MapViewport(MapPoint(x.coerceIn(0.0,1.0), y.coerceIn(0.0,1.0)), zoom)
}
