/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.tiles

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.TileKey
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.core.mapengine.isValidXyz

/** Full canonical XYZ coverage at every source level in [levels]. */
class WorldTileCoverage internal constructor(val levels: ZoomRange, val tileSize: Int) {
    fun sourceKey(level: Int, row: Long, column: Long): TileKey? {
        if (level !in levels.min..levels.max) return null
        return TileKey(level, column, row).takeIf { it.isValidXyz() }
    }
}

fun worldTileCoverage(levels: ZoomRange, tileSize: Int): WorldTileCoverage? {
    if (levels.min !in 0..63 || levels.max !in levels.min..63 || tileSize !in 1..4096) return null
    return WorldTileCoverage(levels, tileSize)
}

fun TilePyramid.worldViewport(viewport: MapViewport): MapViewport {
    val side = (1L shl levels.min).toDouble()
    return MapViewport(MapPoint((originColumn + viewport.center.x * columns) / side,
        (originRow + viewport.center.y * rows) / side), viewport.scale * side / columns, viewport.rotation)
}

fun TilePyramid.localViewport(world: MapViewport): MapViewport {
    val side = (1L shl levels.min).toDouble()
    return MapViewport(MapPoint((world.center.x * side - originColumn) / columns,
        (world.center.y * side - originRow) / rows), world.scale * columns / side, world.rotation)
}

fun TilePyramid.worldWindow(window: MapWindow): MapWindow {
    val side = (1L shl levels.min).toDouble()
    return MapWindow((originColumn + window.left * columns) / side, (originRow + window.top * rows) / side,
        (originColumn + window.right * columns) / side, (originRow + window.bottom * rows) / side)
}
