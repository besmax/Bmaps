/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal actual fun createMirClusterBackend(): MirClusterBackend {
    check(mirNativeAvailable()) { "Native Mir clustering unavailable" }
    return JniMirClusterIndex()
}

private const val POINT_WORDS = 5
private const val NODE_WORDS = 6

private class JniMirClusterIndex : MirClusterBackend {
    private val handle = MirJni.clusterCreate().also { check(it != 0L) { "Could not allocate the Mir cluster index" } }

    override fun <T> locked(action: () -> T): T = synchronized(this, action)

    override fun replace(points: List<MirClusterPoint>): Boolean {
        require(points.size <= Int.MAX_VALUE / POINT_WORDS) { "Cluster catalog exceeds the JNI array limit" }
        val packed = LongArray(points.size * POINT_WORDS)
        var offset = 0
        for (point in points) {
            packed[offset++] = point.id
            packed[offset++] = point.group
            packed[offset++] = point.x.toRawBits()
            packed[offset++] = point.y.toRawBits()
            packed[offset++] = if (point.clusterable) 1L else 0L
        }
        return MirJni.clusterReplace(handle, packed)
    }

    override fun query(request: MirClusterRequest): MirClusterSnapshot {
        val packed = checkNotNull(MirJni.clusterQuery(
            handle, request.left, request.top, request.right, request.bottom, request.unitsPerPixelX,
            request.unitsPerPixelY, request.diameterPx, request.selectedId != null, request.selectedId ?: 0L,
        )) { "Mir cluster query failed" }
        val result = packed[0]
        try {
            val nodes = List((packed.size - 1) / NODE_WORDS) { index ->
                val offset = 1 + index * NODE_WORDS
                MirClusterNode(
                    key = packed[offset],
                    id = packed[offset + 1],
                    x = Double.fromBits(packed[offset + 2]),
                    y = Double.fromBits(packed[offset + 3]),
                    count = packed[offset + 4].toInt(),
                    radiusPx = Double.fromBits(packed[offset + 5]),
                )
            }
            return JniClusterSnapshot(result, nodes)
        } catch (failure: Throwable) {
            MirJni.clusterReleaseResult(result)
            throw failure
        }
    }

    override fun close() = MirJni.clusterDestroy(handle)
}

private class JniClusterSnapshot(private val result: Long, override val nodes: List<MirClusterNode>) : MirClusterSnapshot {
    override fun members(index: Int): LongArray =
        checkNotNull(MirJni.clusterMembers(result, index)) { "Mir cluster membership could not be copied" }

    override fun close() = MirJni.clusterReleaseResult(result)
}
