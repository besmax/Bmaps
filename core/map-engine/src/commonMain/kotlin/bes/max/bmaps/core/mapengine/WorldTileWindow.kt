/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlin.math.floor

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

fun worldTileWindow(levels: ZoomRange, tileSize: Int, world: MapViewport, previous: TilePyramid? = null): TilePyramid? {
    if (levels.min !in 0..30 || levels.max !in levels.min..30 || !world.center.isValid) return null
    return worldTileCoverage(levels, tileSize)?.fitLegacyWindow(world, previous)
}

private fun WorldTileCoverage.fitLegacyWindow(world: MapViewport, previous: TilePyramid?): TilePyramid? {
    val global = TilePyramid(levels, columns = 1 shl levels.min, rows = 1 shl levels.min, tileSize = tileSize)
    if (global.engineSize() != null) return global
    if (levels.min > 8) return null
    val regional = world.scale >= if (previous?.levels?.min == 8) 16_384 else 32_768
    if (!regional) {
        val maxGlobal = (levels.max downTo levels.min).firstOrNull {
            global.copy(levels = ZoomRange(levels.min, it)).engineSize() != null
        } ?: return null
        return global.copy(levels = ZoomRange(levels.min, maxGlobal))
    }
    if (previous?.levels?.min == 8) {
        val local = previous.localViewport(world).center
        if (local.x in 0.25..0.75 && local.y in 0.25..0.75) return previous
    }
    return TilePyramid(ZoomRange(8, levels.max),
        originColumn = (floor(world.center.x * 256).toLong() - 2).coerceIn(0, 252),
        originRow = (floor(world.center.y * 256).toLong() - 2).coerceIn(0, 252),
        columns = 4, rows = 4, tileSize = tileSize).takeIf { it.engineSize() != null }
}
