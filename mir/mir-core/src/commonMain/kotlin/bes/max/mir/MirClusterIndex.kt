/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * One anchor in the native planar cluster catalog.
 *
 * @property id Stable identifier, unique across the catalog.
 * @property x Finite horizontal coordinate in caller-defined plane units.
 * @property y Finite vertical coordinate in the same plane.
 * @property group Only clusterable points with the same group may be combined. Defaults to zero.
 * @property clusterable False keeps the point separate at every scale.
 */
data class MirClusterPoint(val id: Long, val x: Double, val y: Double, val group: Long = 0, val clusterable: Boolean = true)

/**
 * A visible singleton or cluster from one spatial query.
 *
 * @property key Lookup key for [MirClusterIndex.members] in the current query result.
 * @property id Identifier of an actual member of the node.
 * @property x Mean horizontal member coordinate in plane units.
 * @property y Mean vertical member coordinate in plane units.
 * @property count Total membership, including members outside the window. One indicates a singleton.
 * @property radiusPx Upper bound on member distance from the centroid, in physical pixels.
 */
data class MirClusterNode(val key: Long, val id: Long, val x: Double, val y: Double, val count: Int, val radiusPx: Double)

/** A native planar cluster catalog. Requires [mirNativeAvailable] at construction. Calls on one index are serialized, including [close]. */
class MirClusterIndex {
    private val backend = createMirClusterBackend()
    private var closed = false
    private var latest: QueryResult? = null

    /**
     * Atomically replaces the catalog with [points] and retires the previous query on success.
     * IDs must be unique and coordinates finite. An invalid replacement throws [IllegalArgumentException]
     * and preserves the previous catalog. A closed index throws [IllegalStateException].
     */
    fun replace(points: List<MirClusterPoint>): Unit = backend.locked {
        checkOpen()
        require(backend.replace(points)) { "Mir rejected the cluster catalog replacement" }
        discardLatest()
    }

    /**
     * Returns nodes with centroids in the inclusive plane rectangle from ([left], [top]) to
     * ([right], [bottom]). [unitsPerPixelX] and [unitsPerPixelY] convert physical pixels to plane
     * distances on each axis. A group’s projected bounding-box diagonal must fit [diameterPx].
     * [selectedId], when present, stays separate. Success replaces the snapshot used by [members].
     *
     * @throws IllegalArgumentException for unordered or nonfinite bounds, or nonpositive or nonfinite scales or diameter.
     * @throws IllegalStateException if the index has been closed.
     */
    fun query(
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        unitsPerPixelX: Double,
        unitsPerPixelY: Double,
        diameterPx: Double,
        selectedId: Long? = null,
    ): List<MirClusterNode> = backend.locked {
        checkOpen()
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() && left <= right && top <= bottom) {
            "Cluster query bounds must be finite and ordered"
        }
        require(unitsPerPixelX.isFinite() && unitsPerPixelX > 0 && unitsPerPixelY.isFinite() && unitsPerPixelY > 0 &&
            diameterPx.isFinite() && diameterPx > 0) { "Cluster query scales and diameter must be finite and positive" }
        val request = MirClusterRequest(left, top, right, bottom, unitsPerPixelX, unitsPerPixelY, diameterPx, selectedId)
        val snapshot = backend.query(request)
        val result = try {
            val positions = HashMap<Long, Int>(snapshot.nodes.size)
            snapshot.nodes.forEachIndexed { index, node ->
                check(positions.put(node.key, index) == null) { "Mir returned duplicate cluster keys" }
            }
            QueryResult(snapshot, positions)
        } catch (failure: Throwable) {
            snapshot.close()
            throw failure
        }
        discardLatest()
        latest = result
        snapshot.nodes
    }

    /**
     * Returns a new array of sorted member IDs for [key] from the latest successful query.
     * A missing key or a replacement since that query yields an empty array. A closed index throws
     * [IllegalStateException].
     */
    fun members(key: Long): LongArray = backend.locked {
        checkOpen()
        val result = latest ?: return@locked LongArray(0)
        val index = result.positions[key] ?: return@locked LongArray(0)
        result.snapshot.members(index)
    }

    /**
     * Releases native index and query storage. Repeated close calls are safe. Subsequent queries,
     * replacements and member lookups on this index fail with [IllegalStateException].
     */
    fun close(): Unit = backend.locked {
        if (!closed) {
            closed = true
            discardLatest()
            backend.close()
        }
    }

    private fun checkOpen() = check(!closed) { "MirClusterIndex is closed" }

    private fun discardLatest() {
        val result = latest
        latest = null
        result?.snapshot?.close()
    }

    private class QueryResult(val snapshot: MirClusterSnapshot, val positions: Map<Long, Int>)
}

internal data class MirClusterRequest(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
    val unitsPerPixelX: Double,
    val unitsPerPixelY: Double,
    val diameterPx: Double,
    val selectedId: Long?,
)

internal interface MirClusterSnapshot {
    val nodes: List<MirClusterNode>
    fun members(index: Int): LongArray
    fun close()
}

internal interface MirClusterBackend {
    fun <T> locked(action: () -> T): T
    fun replace(points: List<MirClusterPoint>): Boolean
    fun query(request: MirClusterRequest): MirClusterSnapshot
    fun close()
}

internal expect fun createMirClusterBackend(): MirClusterBackend
