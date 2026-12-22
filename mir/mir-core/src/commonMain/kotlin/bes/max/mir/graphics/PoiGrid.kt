/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import kotlin.math.*

/** A caller-owned point. Keep properties stable while an order or frame is reused. */
interface PoiSymbol {
    /** Horizontal world coordinate. */
    val x: Double
    /** Vertical world coordinate. */
    val y: Double
    /** Catalog key used for the texture and deterministic ordering. */
    val icon: String
    /** Effective alpha multiplier in [0, 1]. */
    val opacity: Float
    /** Larger values precede smaller ones in spatial ordering and overflow selection. */
    val priority: Int get() = 0
    /** Persistent tie breaker for coincident symbols with the same icon. */
    val stableId: Long get() = 0L
}

internal const val POI_LIMIT = 2048

/** Map-anchored ordering tier. Cache by grid equality and immutable input revision. */
class PoiGrid private constructor(private val width: Double, private val height: Double) {
    /** Factories for quantized map-space grids. */
    companion object {
        /** Quantizes positive world spans [width] and [height] independently to avoid drift on pan. */
        fun forSpan(width: Double, height: Double): PoiGrid {
            fun step(span: Double): Double {
                require(span.isFinite() && span > 0)
                return 2.0.pow(round(log2(span)) - 3).coerceAtLeast(Double.MIN_VALUE)
            }
            return PoiGrid(step(width), step(height))
        }
    }

    internal fun bucket(point: PoiSymbol): Int {
        val x = floor(point.x / width * 4).toLong()
        val y = floor(point.y / height * 4).toLong()
        return ((x and 31) + (y and 31) * 32).toInt()
    }

    /** Compares the quantized spans with [other]. */
    override fun equals(other: Any?) = other is PoiGrid && width == other.width && height == other.height

    /** Hash of both quantized spans. */
    override fun hashCode() = 31 * width.hashCode() + height.hashCode()

    /** Collect synchronously through [collect]. Above 16,384 points return null for [PoiCandidates]. */
    fun <T : PoiSymbol> prepare(collect: ((T) -> Unit) -> Unit): List<T>? {
        val points = ArrayList<T>()
        val limit = POI_LIMIT * 8
        collect { if (points.size <= limit) points.add(it) }
        return if (points.size > limit) null else order(points)
    }

    /** Interleave cells in [points] within each priority, independent of tile arrival order. */
    fun <T : PoiSymbol> order(points: List<T>): List<T> {
        if (points.size < 2) return points
        val tiers = points.groupBy { it.priority }
        return tiers.keys.sortedDescending().flatMap { interleave(tiers.getValue(it)) }
    }

    private fun <T : PoiSymbol> interleave(points: List<T>): List<T> {
        val groups = points.groupBy { floor(it.x / width).toLong() to floor(it.y / height).toLong() }
        val cells = groups.entries.sortedWith(compareBy({ it.key.second }, { it.key.first }))
        val iterators = cells.map { (cell, items) ->
            items.sortedWith(compareBy<T> {
                val dx = it.x / width - (cell.first + .5)
                val dy = it.y / height - (cell.second + .5)
                dx * dx + dy * dy
            }.thenBy { it.x }.thenBy { it.y }.thenBy { it.icon }.thenBy { it.stableId }).iterator()
        }.toMutableList()
        return buildList {
            while (iterators.isNotEmpty()) {
                iterators.removeAll {
                    add(it.next())
                    !it.hasNext()
                }
            }
        }
    }
}

/** Bounded spatial sample for streams too large to cache. Supply only eligible visible points.
 * With [grid], reserve one representative per occupied subdivision of a repeating 32 × 32 grid.
 */
class PoiCandidates<T : PoiSymbol>(private val grid: PoiGrid? = null) {
    private class Candidate<T : PoiSymbol>(val poi: T, val order: Int) : Comparable<Candidate<T>> {
        private val rank = (31 * poi.x.hashCode() + poi.y.hashCode()) * -1640531527

        override fun compareTo(other: Candidate<T>): Int {
            val priority = poi.priority.compareTo(other.poi.priority)
            if (priority != 0) return priority
            val result = rank.compareTo(other.rank)
            if (result != 0) return result
            return compareValuesBy(poi, other.poi, { it.x }, { it.y }, { it.icon }, { it.stableId })
        }
    }

    private val kept = ArrayList<Candidate<T>>()
    private val cells = mutableMapOf<Int, Candidate<T>>()
    private var order = 0

    /** Up to 2,048 retained symbols in input order for subsequent [PoiGrid.order]. */
    val entries: List<T> get() {
        if (cells.isEmpty()) return kept.sortedBy { it.order }.map { it.poi }
        val selected = cells.values.associateByTo(mutableMapOf()) { it.order }
        for (entry in kept.sortedDescending()) {
            if (selected.size == POI_LIMIT) break
            selected[entry.order] = entry
        }
        return selected.values.sortedBy { it.order }.map { it.poi }
    }

    /** Offer one [poi] without retaining the rejected portion of the stream. */
    fun offer(poi: T) {
        val entry = Candidate(poi, order++)
        if (grid != null) {
            val key = grid.bucket(poi)
            val previous = cells[key]
            if (previous == null || previous < entry) cells[key] = entry
        }
        if (kept.size < POI_LIMIT) {
            var index = kept.size
            kept.add(entry)
            while (index > 0) {
                val parent = (index - 1) / 2
                if (kept[parent] <= entry) break
                kept[index] = kept[parent]
                index = parent
            }
            kept[index] = entry
            return
        }
        if (entry <= kept[0]) return
        var index = 0
        while (2 * index + 1 < kept.size) {
            var child = 2 * index + 1
            if (child + 1 < kept.size && kept[child + 1] < kept[child]) child++
            if (entry <= kept[child]) break
            kept[index] = kept[child]
            index = child
        }
        kept[index] = entry
    }
}
