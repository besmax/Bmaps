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

/**
 * Absolute position relative to the top-left corner of the viewport.
 * @property x Finite horizontal coordinate in physical pixels, increasing to the right.
 * @property y Finite vertical coordinate in physical pixels, increasing downward.
 */
data class ClusterPoint(val x: Double, val y: Double) {
    init { require(x.isFinite() && y.isFinite()) }
}

/** Selects the actions that the expansion policy may propose. */
enum class ClusterExpansionMode {
    /** Try a zoom that separates members, then a spider layout, then the member list. */
    AUTO,

    /** Try a splitting zoom and fall back to the member list. */
    ZOOM,

    /** Try individual screen targets and fall back to the member list. */
    SPIDER,

    /** Open the member list directly. */
    LIST,
}

/** Action proposed when interacting with a group. The caller applies it to its camera or UI. */
sealed interface ClusterExpansion {
    /**
     * Zoom around the cluster to separate its members.
     * @property scale Absolute target camera scale, in the same units as the scale passed to the policy.
     */
    data class Zoom(val scale: Double) : ClusterExpansion

    /**
     * Temporary hit targets for individual members. Keep original map positions separately.
     * @property positions Target centers in absolute screen pixels, in the caller’s stable member order.
     */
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
 * Plans a splitting zoom, separated hit targets, or a member list for a group.
 *
 * @param mode Permitted actions and fallback order.
 * @param maxSpiderItems Maximum number of spider targets, from 0 to 64.
 * @param minSpacingPx Minimum center spacing in physical pixels. Use at least the hit-target diameter.
 * @param edgePaddingPx Minimum target-center distance from the viewport boundary, in pixels.
 * @param minZoomFactor Minimum proposed zoom multiplier before capping at the camera limit. Must exceed one.
 * @param splitThresholdPx Inclusive diameter used by the grouping predicate, in physical pixels.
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
     * Plans an action for [count] members around [center] in a [widthPx] by [heightPx] viewport.
     * [radiusPx] is the current projected extent used by the grouping predicate. For a bounding-box
     * diagonal predicate, pass the diagonal here. [scale] and [maxScale] are absolute camera scales.
     * Invalid dimensions or scales, a single member, or an infeasible layout yield [ClusterExpansion.ListMembers].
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
