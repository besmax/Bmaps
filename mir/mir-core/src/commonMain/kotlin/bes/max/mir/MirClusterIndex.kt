/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

data class MirClusterPoint(val id: Long, val x: Double, val y: Double, val group: Long = 0, val clusterable: Boolean = true)

/** [id] identifies a real member, and ([x], [y]) is the node's centroid in plane units. */
data class MirClusterNode(val key: Long, val id: Long, val x: Double, val y: Double, val count: Int, val radiusPx: Double)

/** A native planar cluster catalog. Calls on one index are serialized, including [close]. */
class MirClusterIndex {
    private val backend = createMirClusterBackend()
    private var closed = false
    private var latest: QueryResult? = null

    /** Replaces the complete catalog. IDs must be unique and coordinates must be finite. */
    fun replace(points: List<MirClusterPoint>): Unit = backend.locked {
        checkOpen()
        require(backend.replace(points)) { "Mir rejected the cluster catalog replacement" }
        discardLatest()
    }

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

    /** Returns sorted member IDs from the latest successful query, until the next query or replacement. */
    fun members(key: Long): LongArray = backend.locked {
        checkOpen()
        val result = latest ?: return@locked LongArray(0)
        val index = result.positions[key] ?: return@locked LongArray(0)
        result.snapshot.members(index)
    }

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
