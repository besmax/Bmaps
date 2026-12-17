/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Absolute screen pixels with the origin at the top left. */
data class ClusterPoint(val x: Double, val y: Double) {
    init { require(x.isFinite() && y.isFinite()) }
}

enum class ClusterExpansionMode { AUTO, ZOOM, SPIDER, LIST }

sealed interface ClusterExpansion {
    data class Zoom(val scale: Double) : ClusterExpansion

    /** Indices refer to the caller's stable member order. Keep the original map positions separately. */
    @ConsistentCopyVisibility
    data class Spider internal constructor(val positions: List<ClusterPoint>) : ClusterExpansion {
        /** Nearest center within the inclusive hit radius. The first member wins exact ties. */
        fun hitTest(point: ClusterPoint, radiusPx: Double): Int? {
            if (!radiusPx.isFinite() || radiusPx < 0.0) return null
            var best = radiusPx
            var index: Int? = null
            for ((i, position) in positions.withIndex()) {
                val distance = hypot(position.x - point.x, position.y - point.y)
                if (distance < best || (index == null && distance == best)) {
                    index = i
                    best = distance
                }
            }
            return index
        }
    }

    /** The caller can page the complete membership without materializing it here. */
    data object ListMembers : ClusterExpansion
}

/**
 * AUTO prefers a splitting zoom, then a spider, then a list. Forced modes fall back to the list.
 * For circular targets use at least their diameter for spacing and their radius for edge padding.
 */
class ClusterExpansionPolicy(
    private val mode: ClusterExpansionMode = ClusterExpansionMode.AUTO,
    private val maxSpiderItems: Int = 12,
    private val minSpacingPx: Double = 56.0,
    private val edgePaddingPx: Double = 28.0,
    private val minZoomFactor: Double = 2.0,
    private val splitThresholdPx: Double = minSpacingPx,
) {
    init {
        require(maxSpiderItems in 0..64)
        require(minSpacingPx.isFinite() && minSpacingPx > 0.0)
        require(edgePaddingPx.isFinite() && edgePaddingPx >= 0.0)
        require(minZoomFactor.isFinite() && minZoomFactor > 1.0)
        require(splitThresholdPx.isFinite() && splitThresholdPx > 0.0)
    }

    /**
     * [radiusPx] is the current projected extent used by the grouping predicate. For a hierarchy
     * grouped by bounding-box diagonal, supply that diagonal and its inclusive cutoff.
     */
    fun plan(
        center: ClusterPoint, count: Int, radiusPx: Double, scale: Double, maxScale: Double,
        widthPx: Double, heightPx: Double,
    ): ClusterExpansion {
        if (mode == ClusterExpansionMode.LIST || count < 2 || !radiusPx.isFinite() || radiusPx < 0.0 ||
            !scale.isFinite() || scale <= 0.0 || !maxScale.isFinite() || maxScale < scale ||
            !widthPx.isFinite() || widthPx <= 0.0 || !heightPx.isFinite() || heightPx <= 0.0) {
            return ClusterExpansion.ListMembers
        }
        if (mode != ClusterExpansionMode.SPIDER && scale < maxScale && radiusPx > 0.0) {
            val threshold = splitThresholdPx / radiusPx
            val target = minOf(maxScale, scale * maxOf(minZoomFactor, threshold * 1.25))
            // Equality still renders the original group.
            if (target > scale && target / scale > threshold) return ClusterExpansion.Zoom(target)
        }
        if (mode == ClusterExpansionMode.ZOOM || count > maxSpiderItems) return ClusterExpansion.ListMembers

        val width = widthPx - 2 * edgePaddingPx
        val height = heightPx - 2 * edgePaddingPx
        if (width < 0.0 || height < 0.0) return ClusterExpansion.ListMembers
        val offsets = ring(count, width, height) ?: grid(count, width, height) ?: return ClusterExpansion.ListMembers
        val positions = place(offsets, center, widthPx, heightPx) ?: return ClusterExpansion.ListMembers
        return ClusterExpansion.Spider(positions)
    }

    private fun ring(count: Int, width: Double, height: Double): List<ClusterPoint>? {
        val radius = maxOf(minSpacingPx, minSpacingPx / (2 * sin(PI / count)))
        if (!radius.isFinite() || radius > maxOf(width, height)) return null
        val offsets = List(count) { index ->
            val angle = 2 * PI * index / count
            ClusterPoint(radius * sin(angle), -radius * cos(angle))
        }
        val spanX = offsets.maxOf { it.x } - offsets.minOf { it.x }
        val spanY = offsets.maxOf { it.y } - offsets.minOf { it.y }
        return offsets.takeIf { spanX <= width && spanY <= height }
    }

    /** A narrow pane can fit a row or compact grid even when the ring would clip. */
    private fun grid(count: Int, width: Double, height: Double): List<ClusterPoint>? {
        fun rows(columns: Int) = (count + columns - 1) / columns
        val columns = (1..count).filter { cols ->
            (cols - 1) * minSpacingPx <= width && (rows(cols) - 1) * minSpacingPx <= height
        }.minByOrNull { cols -> maxOf(cols, rows(cols)) } ?: return null
        val rows = rows(columns)
        return List(count) { index ->
            val row = index / columns
            val rowSize = minOf(columns, count - row * columns)
            val x = (index % columns - (rowSize - 1) * .5) * minSpacingPx
            val y = (row - (rows - 1) * .5) * minSpacingPx
            ClusterPoint(x, y)
        }
    }

    /** Translate the whole pattern before rounding the edges so neighboring hits stay separate. */
    private fun place(
        offsets: List<ClusterPoint>, center: ClusterPoint, width: Double, height: Double,
    ): List<ClusterPoint>? {
        val right = width - edgePaddingPx
        val bottom = height - edgePaddingPx
        val minX = edgePaddingPx - offsets.minOf { it.x }
        val minY = edgePaddingPx - offsets.minOf { it.y }
        val maxX = right - offsets.maxOf { it.x }
        val maxY = bottom - offsets.maxOf { it.y }
        if (minX > maxX || minY > maxY) return null
        val x = center.x.coerceIn(minX, maxX)
        val y = center.y.coerceIn(minY, maxY)
        val positions = ArrayList<ClusterPoint>(offsets.size)
        for (offset in offsets) {
            val point = ClusterPoint((x + offset.x).coerceIn(edgePaddingPx, right),
                (y + offset.y).coerceIn(edgePaddingPx, bottom))
            // A large coordinate can lose small offsets in floating-point addition.
            if (positions.any { hypot(it.x - point.x, it.y - point.y) < minSpacingPx * (1.0 - 1e-12) }) return null
            positions.add(point)
        }
        return positions
    }
}
