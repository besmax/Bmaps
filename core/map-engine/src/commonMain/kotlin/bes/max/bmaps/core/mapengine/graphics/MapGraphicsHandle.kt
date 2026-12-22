/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.graphics

import androidx.compose.ui.geometry.Offset
import bes.max.mir.ScenePoint
import bes.max.mir.graphics.PerspectiveView
import bes.max.mir.graphics.TerrainSurface

enum class MapGraphicsMode { Off, Glow, Heatmap, Divider, Lens, Relief, Perspective, Terrain, City, Flight }

data class MapGraphicsHandle(val mode: MapGraphicsMode, val x: Float, val y: Float, val width: Int, val height: Int,
    val view: PerspectiveView? = null, val surface: TerrainSurface? = null)

internal fun MapGraphicsHandle?.tilePixel(pixel: Offset): ScenePoint? {
    val screen = ScenePoint(pixel.x.toDouble(), pixel.y.toDouble())
    val mesh = this?.surface
    if (mesh != null) return mesh.pick(screen)
    val plane = this?.view ?: return screen
    return plane.ground(screen)
}
