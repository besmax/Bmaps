/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.StrokePaint
import bes.max.mir.StrokeStyle
import kotlin.math.hypot
import kotlin.math.roundToInt

// The first row of cells holds a horizontal ramp with vertical coverage. The remaining
// cells hold one round cap per ramp sample. A segment and its joins use the same texture.
internal class StrokeBrush(style: StrokeStyle) {
    val radius = style.widthPx * .5 + 1
    private val gradient = style.paint as? StrokePaint.Gradient
    private val ramp = gradient?.ramp
    private val minimum = ramp?.get(0)?.first ?: 0.0
    private val maximum = ramp?.get(ramp.stopCount - 1)?.first ?: 1.0
    private val width = if (gradient == null) CELL else 256
    private val height = if (gradient == null) 2 * CELL else 17 * CELL
    private val last = if (gradient == null) 0 else 252
    private val span = maximum - minimum
    val image: TextureImage

    init {
        require(style.widthPx in 1.0..12.0 && span.isFinite() && span > 0)
        if (ramp != null) for (i in 0 until ramp.stopCount) require(ramp[i].second ushr 24 == 255)
        val data = ByteArray(width * height * 4)
        val solid = (style.paint as? StrokePaint.Solid)?.argb
        fun put(x: Int, y: Int, color: Int, distance: Double) {
            val coverage = (radius - .5 - distance).coerceIn(.0, 1.0)
            val index = (y * width + x) * 4
            for (i in 0..2) data[index+i] = (((color ushr (16 - 8*i)) and 255) * coverage).roundToInt().toByte()
            data[index+3] = (coverage * 255).roundToInt().toByte()
        }
        fun offset(i: Int) = (2.0 * i / (CELL - 2) - 1) * radius
        for (u in 0 until width) {
            val color = solid ?: if (u >= 254) checkNotNull(gradient).missingColor
                else if (u >= last) checkNotNull(ramp).colorAt(maximum)
                else checkNotNull(ramp).colorAt(minimum + span * (u.toDouble() / last))
            require(color ushr 24 == 255)
            for (y in 0 until CELL) {
                put(u, y, color, kotlin.math.abs(offset(y)))
                if (solid == null || u == 0) for (x in 0 until CELL) {
                    put(u % CELL * CELL + x, (1 + u / CELL) * CELL + y, color, hypot(offset(x), offset(y)))
                }
            }
        }
        image = TextureImage(width, height, data)
    }

    fun coordinate(value: Double): Double = when {
        gradient == null -> 0.0
        value.isNaN() -> 255.0
        else -> ((value - minimum) / span).coerceIn(.0, 1.0) * last
    }

    fun strip(a: Double, b: Double): FloatArray = region(a, .0, b, CELL - 2.0)

    fun cap(u: Double): FloatArray {
        val cell = u.roundToInt()
        val x = (cell % CELL * CELL).toDouble()
        val y = ((1 + cell / CELL) * CELL).toDouble()
        return region(x, y, x + (CELL - 2) * .5, y + CELL - 2)
    }

    private fun region(a: Double, b: Double, c: Double, d: Double): FloatArray {
        val l = ((a + .5) / width).toFloat()
        val r = ((c + .5) / width).toFloat()
        val t = ((b + .5) / height).toFloat()
        val bottom = ((d + .5) / height).toFloat()
        return floatArrayOf(l,t, r,t, r,bottom, l,bottom)
    }

    private companion object { const val CELL = 16 }
}
