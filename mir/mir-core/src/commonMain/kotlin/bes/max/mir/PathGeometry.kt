/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Immutable open runs in a shared world plane. Coincident points retain their sample indices.
 */
class PathGeometry private constructor(internal val xy: DoubleArray, breaks: IntArray) {
    /**
     * Copies the supplied points in traversal order.
     * @param points World vertices in one or more open runs.
     * @param breaks Strictly increasing indices of later run starts. Every run needs at least two vertices.
     */
    constructor(points: List<ScenePoint>, breaks: IntArray = intArrayOf()) : this(pack(points), breaks)

    /** Compact path construction without per-vertex objects. */
    companion object {
        /**
         * Creates one continuous run from a copy of [coordinates].
         * @param coordinates Interleaved finite x and y values for at least two vertices.
         */
        fun packed(coordinates: DoubleArray): PathGeometry {
            require(coordinates.size >= 4 && coordinates.size % 2 == 0)
            val copy = coordinates.copyOf()
            require(copy.all { it.isFinite() })
            return PathGeometry(copy, intArrayOf())
        }

        private fun pack(points: List<ScenePoint>): DoubleArray {
            require(points.size <= Int.MAX_VALUE / 2)
            val data = DoubleArray(points.size * 2)
            points.forEachIndexed { index, point ->
                data[2 * index] = point.x
                data[2 * index + 1] = point.y
            }
            return data
        }
    }

    private val runs = IntArray(breaks.size + 1)

    init {
        for (i in breaks.indices) {
            val next = breaks[i]
            require(next in 0 until vertexCount && next - runs[i] >= 2) { "Invalid run start at vertex $next" }
            runs[i + 1] = next
        }
        require(vertexCount - runs.last() >= 2) { "A run requires at least two vertices" }
    }

    /** Number of continuous runs in traversal order. */
    val runCount: Int get() = runs.size

    /** Returns the first vertex index of zero-based [run]. */
    fun runStart(run: Int): Int = runs[run]

    /** Number of original vertices across all runs. */
    val vertexCount: Int get() = xy.size / 2

    /** Number of edges, excluding connections across breaks. */
    val segmentCount: Int get() = vertexCount - runCount

    /** Returns the original point at zero-based [vertex]. */
    operator fun get(vertex: Int): ScenePoint {
        if (vertex !in 0 until vertexCount) throw IndexOutOfBoundsException("Vertex $vertex")
        return ScenePoint(xy[2 * vertex], xy[2 * vertex + 1])
    }

    /** Returns the first vertex index of [segment]. Its end is the next vertex. */
    fun startVertex(segment: Int): Int {
        if (segment !in 0 until segmentCount) throw IndexOutOfBoundsException("Segment $segment")
        var low = 0
        var high = runs.size
        while (high - low > 1) {
            val mid = low + (high - low) / 2
            // Each earlier break removes one edge from the compact segment sequence.
            if (runs[mid] - mid <= segment) low = mid else high = mid
        }
        return segment + low
    }
}
