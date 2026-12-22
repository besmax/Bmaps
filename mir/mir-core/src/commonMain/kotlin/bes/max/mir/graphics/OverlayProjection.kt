/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint
import kotlin.math.*

/**
 * Project a rectangular world window from [left], [top] to [right], [bottom] into a [width] by
 * [height] pixel viewport. Apply [degrees] clockwise about its center before optional [perspective].
 */
class OverlayProjection(
    private val width: Int, private val height: Int,
    private val left: Double, private val top: Double, right: Double, bottom: Double,
    degrees: Double, private val perspective: PerspectiveView? = null,
) {
    private val spanX = right - left
    private val spanY = bottom - top
    private val cx = width * .5
    private val cy = height * .5
    private val c = cos(degrees * (PI / 180))
    private val s = sin(degrees * (PI / 180))

    init {
        require(width > 0 && height > 0 && degrees.isFinite())
        require(spanX.isFinite() && spanY.isFinite() && spanX > 0 && spanY > 0)
        require(perspective == null || perspective.width == width && perspective.height == height)
    }

    /** Map world [x], [y] at [elevation] pixels to the screen, returning null outside the depth interval. */
    fun project(x: Double, y: Double, elevation: Double = 0.0): ScenePoint? {
        val dx = (x - left) / spanX * width - cx
        val dy = (y - top) / spanY * height - cy
        val rx = cx + c * dx - s * dy
        val ry = cy + s * dx + c * dy
        if (!rx.isFinite() || !ry.isFinite()) return null
        val point = ScenePoint(rx, ry)
        return if (perspective == null) point else perspective.project(point, elevation)
    }

    /** Recover the world plane at screen pixel [x], [y], including pixels outside the viewport. */
    fun ground(x: Double, y: Double): ScenePoint? {
        if (!x.isFinite() || !y.isFinite()) return null
        val flat = perspective?.let { it.ground(ScenePoint(x, y)) ?: return null }
        val dx = (flat?.x ?: x) - cx
        val dy = (flat?.y ?: y) - cy
        val wx = left + spanX * (cx + (c * dx + s * dy)) / width
        val wy = top + spanY * (cy + (c * dy - s * dx)) / height
        return if (wx.isFinite() && wy.isFinite()) ScenePoint(wx, wy) else null
    }
}
