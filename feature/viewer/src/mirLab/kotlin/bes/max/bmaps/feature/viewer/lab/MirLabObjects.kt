/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import kotlin.math.hypot

internal data class MirLabVisible(
    val objects: List<MirLabObject>,
    val clusterCounts: Map<Int, Int>,
    val visibleCount: Int,
    /** Visible members neither drawn individually nor represented in a displayed cluster. */
    val omitted: Int,
    private val groups: Map<Int, LabGroup> = emptyMap(),
) {
    fun group(id: Int) = groups[id]
}

internal data class LabGroup(val ids: List<Int>, val center: MapPoint, val radiusPx: Float, val separationPx: Int = 32, val key: Long = 0) {
    fun focus(scale: Double, maximum: Double): MapViewport? {
        if (scale >= maximum || radiusPx <= 0.0 || radiusPx * (maximum / scale) <= separationPx) return null
        val factor = maxOf(2.0, (separationPx * 1.25) / radiusPx)
        return MapViewport(center, minOf(maximum, scale * factor))
    }
}

/** Reversed canonical X bounds explicitly cross the seam. Ordinary windows retain package clipping. */
internal fun MirLabScene.visibleObjects(
    window: MapWindow,
    size: IntSize,
    elapsedMillis: Long,
    cluster: Boolean,
    limit: Int,
    retained: Set<Int> = emptySet(),
    selectedId: Int? = null,
    separationPx: Int = 32,
): MirLabVisible {
    require(separationPx > 0)
    val wrapped = window.left > window.right && window.left in 0.0..1.0 && window.right in 0.0..1.0
    val spanX = if (wrapped) (1.0 - window.left) + window.right else window.right - window.left
    val spanY = window.bottom - window.top
    if (size.width <= 0 || size.height <= 0 || !spanX.isFinite() || !spanY.isFinite() || spanX <= 0 || spanY <= 0) {
        return MirLabVisible(emptyList(), emptyMap(), 0, 0)
    }

    val visible = if (wrapped) {
        val west = query(window.copy(right = 1.0), elapsedMillis)
        val east = query(window.copy(left = 0.0), elapsedMillis)
        (west + east).sortedBy { it.id }
    } else query(window, elapsedMillis)
    if (limit <= 0 || visible.isEmpty()) return MirLabVisible(emptyList(), emptyMap(), visible.size, visible.size)
    if (!cluster && visible.size <= limit) return MirLabVisible(visible, emptyMap(), visible.size, 0)

    // The scene returns stable ID order, giving the track cursor and original edit handles priority.
    val grid = MarkerGrid(size, separationPx)
    val chosen = mutableListOf<MirLabObject>()
    val groups = mutableListOf<MarkerGrid.Anchor>()
    val selected = if (cluster && selectedId != null) visible.firstOrNull { it.id == selectedId } else null
    if (selected != null) chosen.add(selected)
    var represented = chosen.size
    // Animation moves the artwork, but must not reassign the viewport budget between neighbors.
    val preserve = !cluster && retained.isNotEmpty()
    val ordered = if (preserve) {
        val (previous, incoming) = visible.partition { it.id in retained }
        previous + incoming
    } else visible
    for (item in ordered) {
        if (item == selected) continue
        val anchor = if (elapsedMillis == 0L || preset == MirLabPreset.TRACK) item.position
            else requireNotNull(objectById(item.id, 0)).position
        val dx = if (wrapped && anchor.x < window.left) (1.0 - window.left) + anchor.x
            else anchor.x - window.left
        val x = (dx / spanX).coerceIn(0.0, 1.0) * size.width
        val y = ((anchor.y - window.top) / spanY).coerceIn(0.0, 1.0) * size.height
        val nearby = if (preserve && item.id in retained) null else grid.nearest(x, y)
        if (nearby != null) {
            if (cluster) {
                nearby.ids.add(item.id)
                val origin = requireNotNull(objectById(nearby.id, if (preset == MirLabPreset.TRACK) elapsedMillis else 0)).position
                val delta = kotlin.math.abs(origin.x - anchor.x)
                val width = if (wrapped) minOf(delta, 1.0 - delta) else delta
                val radius = hypot(width * size.width / spanX, (origin.y - anchor.y) * size.height / spanY)
                nearby.radius = maxOf(nearby.radius, radius)
                if (nearby.ids.size == 2) groups.add(nearby)
                represented++
            }
        } else if (chosen.size < limit) {
            grid.insert(item.id, x, y)
            chosen.add(item)
            represented++
            if (!cluster && chosen.size == limit) break
        }
    }
    if (!cluster && chosen.size < limit) {
        // Prefer separated objects under pressure, then use spare slots for coincident individuals.
        val retained = chosen.mapTo(mutableSetOf()) { it.id }
        for (item in visible) {
            if (item.id in retained) continue
            chosen.add(item)
            if (chosen.size == limit) break
        }
        represented = chosen.size
    }
    if (!cluster) chosen.sortBy { it.id }
    val membership = groups.associate { group ->
        group.id to LabGroup(group.ids.toList(), requireNotNull(objectById(group.id, elapsedMillis)).position, group.radius.toFloat(), separationPx)
    }
    return MirLabVisible(chosen, membership.mapValues { it.value.ids.size }, visible.size, visible.size - represented, membership)
}

private class MarkerGrid(size: IntSize, private val separationPx: Int) {
    class Anchor(val id: Int, val x: Double, val y: Double, val next: Anchor?) {
        val ids = mutableListOf(id)
        var radius = 0.0
    }

    private val columns = size.width / separationPx + 1
    private val rows = size.height / separationPx + 1
    private val cellCount = columns.toLong() * rows
    // Direct lookup avoids boxed hash keys per neighbor in phone-sized viewports.
    private val cells = if (cellCount <= 16_384) arrayOfNulls<Anchor>(cellCount.toInt()) else null
    private val sparse = mutableMapOf<Long, Anchor>()

    fun insert(id: Int, x: Double, y: Double) {
        val key = cell(y).toLong() * columns + cell(x)
        if (cells != null) {
            cells[key.toInt()] = Anchor(id, x, y, cells[key.toInt()])
        } else {
            sparse[key] = Anchor(id, x, y, sparse[key])
        }
    }

    fun nearest(x: Double, y: Double): Anchor? {
        val col = cell(x)
        val row = cell(y)
        var best: Anchor? = null
        var closest = separationPx.toDouble() * separationPx
        for (r in maxOf(0, row - 1)..minOf(rows - 1, row + 1)) {
            for (c in maxOf(0, col - 1)..minOf(columns - 1, col + 1)) {
                val key = r.toLong() * columns + c
                var anchor = if (cells != null) cells[key.toInt()] else sparse[key]
                while (anchor != null) {
                    val dx = anchor.x - x
                    val dy = anchor.y - y
                    val distance = dx * dx + dy * dy
                    if (distance < closest || (distance == closest && (best == null || anchor.id < best.id))) {
                        closest = distance
                        best = anchor
                    }
                    anchor = anchor.next
                }
            }
        }
        return best
    }

    private fun cell(pixel: Double) = (pixel / separationPx).toInt()
}
