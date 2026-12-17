/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir

import bes.max.mir.cinterop.MIR_CLUSTER_NEVER
import bes.max.mir.cinterop.mir_cluster_point
import bes.max.mir.cinterop.mir_cluster_result_destroy
import bes.max.mir.cinterop.mir_cluster_result_items
import bes.max.mir.cinterop.mir_cluster_result_members
import bes.max.mir.cinterop.mir_cluster_result_size
import bes.max.mir.cinterop.mir_clusters_create
import bes.max.mir.cinterop.mir_clusters_destroy
import bes.max.mir.cinterop.mir_clusters_query
import bes.max.mir.cinterop.mir_clusters_replace
import cnames.structs.mir_cluster_result
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSLock

internal actual fun createMirClusterBackend(): MirClusterBackend = IosMirClusterIndex()

private class IosMirClusterIndex : MirClusterBackend {
    private val lock = NSLock()
    private val handle = checkNotNull(mir_clusters_create()) { "Could not allocate the Mir cluster index" }

    override fun <T> locked(action: () -> T): T {
        lock.lock()
        return try {
            action()
        } finally {
            lock.unlock()
        }
    }

    override fun replace(points: List<MirClusterPoint>): Boolean = memScoped {
        val packed = if (points.isEmpty()) null else allocArray<mir_cluster_point>(points.size)
        if (packed != null) points.forEachIndexed { index, point ->
            val target = packed[index]
            target.id = point.id
            target.group = point.group
            target.x = point.x
            target.y = point.y
            target.flags = if (point.clusterable) 0u else MIR_CLUSTER_NEVER.toUInt()
        }
        mir_clusters_replace(handle, packed, points.size.toULong()) != 0
    }

    override fun query(request: MirClusterRequest): MirClusterSnapshot = memScoped {
        val selected = request.selectedId?.let { id -> alloc<LongVar>().apply { value = id }.ptr }
        val result = checkNotNull(mir_clusters_query(
            handle, request.left, request.top, request.right, request.bottom, request.unitsPerPixelX,
            request.unitsPerPixelY, request.diameterPx, selected,
        )) { "Mir cluster query failed" }
        try {
            val count = mir_cluster_result_size(result).clusterArraySize()
            val nodes = if (count == 0) emptyList() else {
                val items = checkNotNull(mir_cluster_result_items(result))
                List(count) { index ->
                    val node = items[index]
                    MirClusterNode(node.key, node.id, node.x, node.y, node.count.clusterArraySize(), node.radius_px)
                }
            }
            IosClusterSnapshot(result, nodes)
        } catch (failure: Throwable) {
            mir_cluster_result_destroy(result)
            throw failure
        }
    }

    override fun close() = mir_clusters_destroy(handle)
}

private class IosClusterSnapshot(
    private val result: CPointer<mir_cluster_result>,
    override val nodes: List<MirClusterNode>,
) : MirClusterSnapshot {
    override fun members(index: Int): LongArray {
        val size = nodes[index].count
        if (size == 0) return LongArray(0)
        return LongArray(size).also { members ->
            members.usePinned {
                check(mir_cluster_result_members(result, index.toULong(), it.addressOf(0), size.toULong()) == size.toULong())
            }
        }
    }

    override fun close() = mir_cluster_result_destroy(result)
}

private fun ULong.clusterArraySize(): Int {
    check(this <= Int.MAX_VALUE.toULong()) { "Mir cluster result exceeds the Kotlin array limit" }
    return toInt()
}
