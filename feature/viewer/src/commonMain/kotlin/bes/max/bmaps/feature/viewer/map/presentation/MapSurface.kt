/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.*
import kotlin.math.*

internal class SurfaceExtent(val pyramid: TilePyramid, val bounds: MapWindow) {
    private val latitude = requireNotNull(pyramid.coordinateAt(MapPoint(
        (bounds.left+bounds.right)/2, (bounds.top+bounds.bottom)/2,
    ))).latitude
    private val span = 2*WebMercator.extent*cos(latitude*PI/180)/2.0.pow(pyramid.levels.min)
    val width = span*pyramid.columns*(bounds.right-bounds.left)
    val height = span*pyramid.rows*(bounds.bottom-bounds.top)

    fun field(columns: Int, rows: Int, heights: FloatArray, route: List<MapPoint>) =
        FieldTerrain(width, heights, emptyList(), route, columns, rows, height, bounds)
}
