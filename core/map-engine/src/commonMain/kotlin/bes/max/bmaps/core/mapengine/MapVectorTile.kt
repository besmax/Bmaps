/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.mir.ScenePoint
import bes.max.mir.VectorTileBatch

/** An already decoded tile placed in normalized map coordinates. */
class MapVectorTile(val bounds: MapWindow, val batch: VectorTileBatch) {
    init {
        require(bounds.left >= 0 && bounds.right <= 1 && bounds.left < bounds.right)
        require(bounds.top >= 0 && bounds.bottom <= 1 && bounds.top < bounds.bottom)
    }
}

internal fun MirGraphicsFrame.withVectors(camera: MapCameraSnapshot, tiles: List<MapVectorTile>): MirGraphicsFrame {
    if (tiles.isEmpty() || tiles.size > 256) return this
    val area = camera.coverageWindow
    val commands = mutableListOf<MirGraphicsQuad>()
    fun corner(x: Double, y: Double): ScenePoint {
        val p = camera.screenPosition(MapPoint(x, y))
        return ScenePoint(p.x.toDouble(), p.y.toDouble())
    }
    for (tile in tiles) {
        val b = tile.bounds
        if (b.right <= area.left || b.bottom <= area.top || b.left >= area.right || b.top >= area.bottom) continue
        if (tile.batch.mesh.size > MAX_QUADS - draws.size - commands.size) return this
        commands.addAll(tile.batch.project(corner(b.left, b.top), corner(b.right, b.top), corner(b.left, b.bottom)))
    }
    return withVectorDraws(commands)
}
