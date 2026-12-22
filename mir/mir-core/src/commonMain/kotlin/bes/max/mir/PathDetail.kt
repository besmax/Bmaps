/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.abs

/**
 * Requires [mirNativeAvailable]. Camera-independent subdivision index for one open run. Build once on a worker and share across frames.
 * Source indices survive culling and simplification. Preparation and storage scale linearly with vertex count.
 * @property geometry Original path in plane units.
 * @param values Optional per-vertex channel whose peaks and missing samples constrain simplification.
 * @param valueTolerance Maximum absolute channel error at corresponding source-index fractions.
 */
class PathDetail(
    val geometry: PathGeometry,
    values: PathValues? = null,
    valueTolerance: Double = 0.0,
) {
    private val errors = DoubleArray(geometry.vertexCount)

    init {
        require(geometry.runCount == 1 && valueTolerance.isFinite() && valueTolerance >= 0)
        val samples = values?.copySamples() ?: doubleArrayOf()
        require(values == null || values.fits(geometry) && samples.size == geometry.vertexCount)
        check(nativeTrackIndex(geometry.xy, samples, valueTolerance, errors))
    }

    /**
     * Returns ordered pairs of original vertex indices for candidate chords, or null if the
     * complete selection exceeds [limit]. Edges can extend outside the rectangle. Clip them
     * before drawing and never connect consecutive pairs across omitted intervals.
     * @param minimum Lower x and y bounds including any desired stroke margin.
     * @param maximum Upper x and y bounds in the same world plane.
     * @param tolerance Maximum deviation in plane units. Use zero to retain every candidate edge.
     * @param limit Maximum number of returned pairs.
     */
    fun edges(minimum: ScenePoint, maximum: ScenePoint, tolerance: Double, limit: Int): IntArray? {
        require(minimum.x <= maximum.x && minimum.y <= maximum.y)
        require(tolerance.isFinite() && tolerance >= 0 && limit in 0..Int.MAX_VALUE / 2)
        val xy = geometry.xy
        var output = IntArray(minOf(limit, 128) * 2)
        var used = 0
        fun visit(a: Int, b: Int): Boolean {
            val mid = (a + b) ushr 1
            val error = if (a == mid) 0.0 else errors[mid]
            val ax = xy[a * 2]
            val ay = xy[a * 2 + 1]
            val bx = xy[b * 2]
            val by = xy[b * 2 + 1]
            // Allow rounding at each subdivision, including cancellation near the origin.
            val magnitude = maxOf(abs(ax), abs(ay), abs(bx), abs(by), abs(error))
            val pad = abs(error) + magnitude * 1e-13 + Double.MIN_VALUE * 64
            if (maxOf(ax, bx) + pad < minimum.x || minOf(ax, bx) - pad > maximum.x ||
                maxOf(ay, by) + pad < minimum.y || minOf(ay, by) - pad > maximum.y) return true
            if (a != mid && (tolerance == 0.0 || error.toBits() < 0 || error > tolerance)) {
                return visit(a, mid) && visit(mid, b)
            }
            if (used == limit * 2) return false
            if (used == output.size) output = output.copyOf(minOf(limit, used) * 2)
            output[used++] = a
            output[used++] = b
            return true
        }
        if (!visit(0, geometry.vertexCount - 1)) return null
        return if (used == output.size) output else output.copyOf(used)
    }
}

internal expect fun nativeTrackIndex(xy: DoubleArray, values: DoubleArray, tolerance: Double, errors: DoubleArray): Boolean
