/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.roundToInt

/**
 * Piecewise linear color scale with clamped ends.
 * @param stops Two or more strictly increasing finite values paired with straight ARGB8 colors.
 */
class ColorRamp(vararg stops: Pair<Double, Int>) {
    private val levels = DoubleArray(stops.size) { stops[it].first + 0.0 }
    private val colors = IntArray(stops.size) { stops[it].second }

    init {
        require(levels.size >= 2) { "A color ramp requires at least two stops" }
        for (i in levels.indices) {
            require(levels[i].isFinite() && (i == 0 || levels[i] > levels[i - 1])) { "Invalid stop at index $i" }
        }
    }

    /** Number of ordered stops. */
    val stopCount: Int get() = levels.size

    /** Returns the numeric value and straight ARGB8 color at zero-based [index]. */
    operator fun get(index: Int): Pair<Double, Int> = levels[index] to colors[index]

    /** Compares the ordered stop values and colors with [other]. */
    override fun equals(other: Any?): Boolean = this === other || other is ColorRamp &&
        levels.contentEquals(other.levels) && colors.contentEquals(other.colors)

    /** Hash of the ordered stop values and colors. */
    override fun hashCode(): Int = 31 * levels.contentHashCode() + colors.contentHashCode()

    /**
     * Maps finite [value] to straight ARGB8. Interpolates premultiplied components in encoded
     * sRGB space, preserving the original packed color at each stop.
     */
    fun colorAt(value: Double): Int {
        require(value.isFinite()) { "Expected a finite color scale input" }
        var low = 0
        var high = levels.lastIndex
        if (value <= levels[low]) return colors[low]
        if (value >= levels[high]) return colors[high]
        while (high - low > 1) {
            val mid = low + (high - low) / 2
            if (levels[mid] == value) return colors[mid]
            if (levels[mid] < value) low = mid else high = mid
        }
        val span = levels[high] - levels[low]
        val t = if (span.isFinite()) (value - levels[low]) / span else
            (value / 2 - levels[low] / 2) / (levels[high] / 2 - levels[low] / 2)
        return mix(colors[low], colors[high], t)
    }

    private fun mix(a: Int, b: Int, t: Double): Int {
        val left = (a ushr 24) * (1 - t)
        val right = (b ushr 24) * t
        val alpha = left + right
        if (alpha.roundToInt() == 0) return 0
        fun component(shift: Int): Int {
            val x = (a ushr shift) and 255
            val y = (b ushr shift) and 255
            return ((x * left + y * right) / alpha).roundToInt() shl shift
        }
        return (alpha.roundToInt() shl 24) or component(16) or component(8) or component(0)
    }
}
