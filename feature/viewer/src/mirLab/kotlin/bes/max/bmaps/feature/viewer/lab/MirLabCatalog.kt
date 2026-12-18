/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.runtime.*
import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.mir.MirClusterIndex
import bes.max.mir.MirClusterNode
import bes.max.mir.MirClusterPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

// The live cursor is a separate overlay. Its motion never invalidates the static spatial hierarchy.
internal fun MirLabScene.clusterCatalog(): List<MirClusterPoint> = buildList(objectCount) {
    for (id in 0 until objectCount) {
        val item = requireNotNull(objectById(id, 0))
        if (item.kind == MirLabKind.TRACK_CURSOR) continue
        val independent = preset == MirLabPreset.SHOWCASE && item.kind != MirLabKind.POINT
        add(MirClusterPoint(id.toLong(), item.position.x, item.position.y, clusterable = !independent))
    }
}

internal fun MirLabVisible.withCursor(cursor: MirLabObject): MirLabVisible =
    copy(objects = listOf(cursor) + objects, visibleCount = visibleCount + 1)

internal fun MirLabScene.clusterFrame(
    nodes: List<MirClusterNode>, limit: Int, selected: Int?, previous: Map<Long, LabGroup>,
    diameter: Int = 32, members: (Long) -> LongArray,
): MirLabVisible {
    val total = nodes.sumOf { it.count }
    val ordered = if (nodes.size <= limit) nodes else nodes.sortedBy {
        when {
            it.id == selected?.toLong() -> Int.MIN_VALUE
            preset == MirLabPreset.SHOWCASE && it.id < 9 -> Int.MIN_VALUE + 1
            else -> -it.count
        }
    }
    val objects = ArrayList<MirLabObject>(minOf(limit, nodes.size))
    val groups = mutableMapOf<Int, LabGroup>()
    var represented = 0
    for (node in ordered.take(limit)) {
        val id = node.id.toInt()
        val center = MapPoint(node.x, node.y)
        objects.add(requireNotNull(objectById(id, 0)).copy(position = center))
        if (node.count > 1) {
            val ids = previous[node.key]?.ids?.takeIf { it.size == node.count } ?: members(node.key).map { it.toInt() }
            check(ids.size == node.count)
            groups[id] = LabGroup(ids, center, node.radiusPx.toFloat(), diameter, key = node.key)
        }
        represented += node.count
    }
    return MirLabVisible(objects, groups.mapValues { it.value.ids.size }, total, total - represented, groups)
}

internal fun adaptiveClusterQuery(
    minimum: Int, limit: Int, width: Int, height: Int, count: Int,
    query: (Int) -> List<MirClusterNode>,
): Pair<Int, List<MirClusterNode>> {
    require(limit > 0 && minimum > 0)
    val spacing = kotlin.math.sqrt(width.toDouble() * height / limit)
    var diameter = if (count > limit * 8) maxOf(minimum, (2.3 * spacing).toInt()) else minimum
    val maximum = maxOf(diameter, kotlin.math.ceil(kotlin.math.hypot(width.toDouble(), height.toDouble())).toInt())
    var nodes = query(diameter)
    if (diameter > minimum && nodes.sumOf { it.count } <= limit) {
        diameter = minimum
        nodes = query(diameter)
    }
    while (true) {
        if (nodes.size <= limit || diameter >= maximum) return diameter to nodes
        diameter = minOf(maximum, kotlin.math.ceil(diameter * 1.5).toInt())
        nodes = query(diameter)
    }
}

private data class LabQuery(val window: MapWindow, val size: IntSize, val selected: Int?, val separation: Int)

internal suspend fun guardClusterSession(failed: () -> Unit, run: suspend () -> Unit) {
    try {
        run()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        currentCoroutineContext().ensureActive()
        failed()
    }
}

@Composable
internal fun clusteredObjects(
    scene: MirLabScene, window: MapWindow?, size: IntSize, selected: Int?, separation: Int, limit: Int,
    failed: () -> Unit,
): MirLabVisible {
    val request by rememberUpdatedState(window?.takeIf {
        size.width > 0 && size.height > 0 && it.right > it.left && it.bottom > it.top
    }?.let { LabQuery(it, size, selected, separation) })
    var result by remember(scene) { mutableStateOf(MirLabVisible(emptyList(), emptyMap(), 0, 0)) }
    LaunchedEffect(scene, limit) {
        guardClusterSession(failed) {
            withContext(Dispatchers.Default) {
                val index = MirClusterIndex()
                try {
                    index.replace(scene.clusterCatalog())
                    var cache = emptyMap<Long, LabGroup>()
                    var selection: Int? = null
                    snapshotFlow { request }.conflate().collect { query ->
                        if (query == null) return@collect
                        val w = query.window
                        val (diameter, nodes) = adaptiveClusterQuery(query.separation, limit, query.size.width,
                            query.size.height, scene.objectCount) { px ->
                            index.query(w.left, w.top, w.right, w.bottom,
                                (w.right - w.left) / query.size.width, (w.bottom - w.top) / query.size.height,
                                px.toDouble(), query.selected?.toLong())
                        }
                        if (selection != query.selected) cache = emptyMap()
                        selection = query.selected
                        val next = scene.clusterFrame(nodes, limit, selection, cache, diameter, index::members)
                        cache = next.clusterCounts.keys.mapNotNull { next.group(it) }.associateBy { it.key }
                        currentCoroutineContext().ensureActive()
                        withContext(Dispatchers.Main.immediate) {
                            if (request?.selected == selection) result = next
                        }
                    }
                } finally {
                    index.close()
                }
            }
        }
    }
    return result
}
