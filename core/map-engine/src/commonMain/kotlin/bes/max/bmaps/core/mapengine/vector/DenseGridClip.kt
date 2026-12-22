/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad

// Crop in the unrotated camera plane so the same edges apply to all three grids.
internal fun MirGraphicsFrame.clipDenseGrid(bounds: MapWindow, window: MapWindow): MirGraphicsFrame {
    fun x(value: Double) = ((value - window.left) * width / (window.right - window.left)).toFloat()
    fun y(value: Double) = ((value - window.top) * height / (window.bottom - window.top)).toFloat()
    val left = x(bounds.left)
    val right = x(bounds.right)
    val top = y(bounds.top)
    val bottom = y(bounds.bottom)
    fun clip(draw: MirGraphicsQuad): MirGraphicsQuad? {
        val xy = draw.xy
        val l = maxOf(left, xy[0])
        val t = maxOf(top, xy[1])
        val r = minOf(right, xy[2])
        val b = minOf(bottom, xy[5])
        if (l >= r || t >= b) return null
        if (l == xy[0] && t == xy[1] && r == xy[2] && b == xy[5]) return draw
        fun u(pixel: Float) = (pixel - xy[0]) / (xy[2] - xy[0])
        fun v(pixel: Float) = (pixel - xy[1]) / (xy[5] - xy[1])
        return draw.copy(
            xy = floatArrayOf(l,t,r,t,r,b,l,b),
            uv = floatArrayOf(u(l),v(t),u(r),v(t),u(r),v(b),u(l),v(b)),
        )
    }
    val current = draws.mapNotNull(::clip)
    return copy(draws = current, outgoing = outgoing.mapNotNull(::clip), backdrop = backdrop.mapNotNull(::clip),
        rasterEnd = minOf(rasterEnd, current.size))
}
