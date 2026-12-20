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
 * @param points Vertices in traversal order, copied on construction.
 * @param breaks Strictly increasing indices of later run starts. Every run needs at least two vertices.
 */
class PathGeometry(points: List<ScenePoint>, breaks: IntArray = intArrayOf()) {
    private val vertices = points.toTypedArray()
    private val runs = IntArray(breaks.size + 1)

    init {
        for (i in breaks.indices) {
            val next = breaks[i]
            require(next in 0 until vertices.size && next - runs[i] >= 2) { "Invalid run start at vertex $next" }
            runs[i + 1] = next
        }
        require(vertices.size - runs.last() >= 2) { "A run requires at least two vertices" }
    }

    /** Number of continuous runs in traversal order. */
    val runCount: Int get() = runs.size

    /** Returns the first vertex index of zero-based [run]. */
    fun runStart(run: Int): Int = runs[run]

    /** Number of original vertices across all runs. */
    val vertexCount: Int get() = vertices.size

    /** Number of edges, excluding connections across breaks. */
    val segmentCount: Int get() = vertexCount - runCount

    /** Returns the original point at zero-based [vertex]. */
    operator fun get(vertex: Int): ScenePoint = vertices[vertex]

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
