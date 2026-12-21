/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.mir.*
import bes.max.mir.graphics.*
import kotlin.math.*

internal class TerrainPreview(area: MapWindow, window: MapWindow, private val view: PerspectiveView) {
    private val left = (area.left-window.left) * view.width / (window.right-window.left)
    private val top = (area.top-window.top) * view.height / (window.bottom-window.top)
    private val width = (area.right-area.left) * view.width / (window.right-window.left)
    private val height = (area.bottom-area.top) * view.height / (window.bottom-window.top)
    private val scale = min(width, height).coerceAtMost(view.height.toDouble())
    private fun point(u: Double, v: Double) = ScenePoint(left + u*width, top + v*height)

    fun surface(frame: MirGraphicsFrame): TerrainSurface? {
        if (scale <= 0 || !scale.isFinite()) return null
        return grid.drape(frame, view, point(0.0,0.0), point(1.0,1.0), scale)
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
