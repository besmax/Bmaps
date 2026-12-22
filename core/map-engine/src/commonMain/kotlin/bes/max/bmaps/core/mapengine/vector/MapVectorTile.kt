/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.MirGestureRotation
import bes.max.bmaps.core.mapengine.camera.coverageWindow
import bes.max.bmaps.core.mapengine.camera.surfaceHeight
import bes.max.bmaps.core.mapengine.graphics.MAX_QUADS
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.mir.ScenePoint
import bes.max.mir.VectorTileBatch

/** An already decoded tile placed in normalized map coordinates. */
class MapVectorTile(val bounds: MapWindow, val batch: VectorTileBatch) {
    init {
        require(bounds.left >= 0 && bounds.right <= 1 && bounds.left < bounds.right)
        require(bounds.top >= 0 && bounds.bottom <= 1 && bounds.top < bounds.bottom)
    }
}

internal fun projectVectors(camera: MapCameraSnapshot, tiles: List<MapVectorTile>): List<MirGraphicsQuad> {
    if (tiles.isEmpty() || tiles.size > 4096) return emptyList()
    val area = camera.coverageWindow
    val commands = mutableListOf<MirGraphicsQuad>()
    val window = camera.visibleWindow
    val rotation = MirGestureRotation(camera.viewport.rotation)
    val width = camera.layout.width.toDouble()
    val height = camera.layout.height.toDouble()
    fun corner(x: Double, y: Double): ScenePoint? {
        val dx = (x - window.left) / (window.right - window.left) * width - width * .5
        val dy = (y - window.top) / (window.bottom - window.top) * height - height * .5
        val px = width * .5 + rotation.c * dx - rotation.s * dy
        val py = height * .5 + rotation.s * dx + rotation.c * dy
        if (!(px.toFloat() * 8).isFinite() || !(py.toFloat() * 8).isFinite()) return null
        if (camera.terrain != null) return camera.perspective?.project(ScenePoint(px,py),
            camera.surfaceHeight(MapPoint(x,y)))
        return ScenePoint(px, py)
    }
    var visible = 0
    for (tile in tiles) {
        val b = tile.bounds
        if (b.right <= area.left || b.bottom <= area.top || b.left >= area.right || b.top >= area.bottom) continue
        if (++visible > 256 || tile.batch.quadCount > MAX_QUADS - commands.size) return emptyList()
        commands.addAll(tile.batch.project(
            corner(b.left, b.top) ?: return emptyList(),
            corner(b.right, b.top) ?: return emptyList(),
            corner(b.left, b.bottom) ?: return emptyList(),
        ))
    }
    return commands
}
