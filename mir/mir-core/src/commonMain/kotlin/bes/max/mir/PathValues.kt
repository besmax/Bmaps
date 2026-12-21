/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Immutable numeric channel. A NaN marks a missing measurement and never breaks geometry.
 * @property name Nonblank, case-sensitive channel name unique on its path.
 */
class PathValues private constructor(val name: String, data: DoubleArray, private val perVertex: Boolean) {
    private val values = data.copyOf()

    init {
        require(name.isNotBlank()) { "Blank channel name" }
        require(values.none { it.isInfinite() }) { "Infinite sample in channel $name" }
    }

    internal fun vertex(index: Int) = values[index]

    internal fun copySamples(): DoubleArray = values.copyOf()

    internal fun fits(geometry: PathGeometry): Boolean =
        values.size == if (perVertex) geometry.vertexCount else geometry.segmentCount

    internal fun sample(geometry: PathGeometry, segment: Int, fraction: Double): Double {
        if (!perVertex) return values[segment]
        val vertex = geometry.startVertex(segment)
        val a = values[vertex]
        val b = values[vertex + 1]
        if (a.isNaN() || b.isNaN()) return Double.NaN
        if (fraction == 0.0) return a
        if (fraction == 1.0) return b
        return if ((a < 0) != (b < 0)) a * (1 - fraction) + b * fraction else a + (b - a) * fraction
    }

    /** Creates channels from copied numeric samples in source order. */
    companion object {
        /**
         * Interpolates [values] along edges. A missing endpoint marks the whole edge as missing.
         * @param name Channel identifier.
         * @param values One finite number or NaN per original vertex.
         */
        fun vertices(name: String, values: DoubleArray): PathValues = PathValues(name, values, true)

        /**
         * Holds [values] constant on each edge.
         * @param name Channel identifier.
         * @param values One finite number or NaN per edge, skipping breaks.
         */
        fun segments(name: String, values: DoubleArray): PathValues = PathValues(name, values, false)
    }
}
