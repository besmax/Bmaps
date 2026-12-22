/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.render.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.tiles.VectorDetail

internal data class VectorTileTransform(
    val x: Double, val y: Double, val rightX: Double, val rightY: Double,
    val bottomX: Double, val bottomY: Double, val clip: MapWindow,
)

// Reconstruct the original MVT basis from the clipped, possibly rotated child.
internal fun MirGraphicsQuad.vectorTransform(detail: VectorDetail): VectorTileTransform? {
    val u = uv
    val left = ((u?.get(0)?.toDouble() ?: 0.0) + detail.x) / detail.factor
    val top = ((u?.get(1)?.toDouble() ?: 0.0) + detail.y) / detail.factor
    val right = ((u?.get(2)?.toDouble() ?: 1.0) + detail.x) / detail.factor
    val bottom = ((u?.get(5)?.toDouble() ?: 1.0) + detail.y) / detail.factor
    if (!(right > left && bottom > top) || opacity <= 0f) return null
    val ux = (xy[2] - xy[0]) / (right - left)
    val uy = (xy[3] - xy[1]) / (right - left)
    val vx = (xy[6] - xy[0]) / (bottom - top)
    val vy = (xy[7] - xy[1]) / (bottom - top)
    val x = xy[0] - ux * left - vx * top
    val y = xy[1] - uy * left - vy * top
    val determinant = ux * vy - uy * vx
    if (determinant == 0.0 || !determinant.isFinite()) return null
    return VectorTileTransform(x, y, x + ux, y + uy, x + vx, y + vy, MapWindow(left, top, right, bottom))
}
