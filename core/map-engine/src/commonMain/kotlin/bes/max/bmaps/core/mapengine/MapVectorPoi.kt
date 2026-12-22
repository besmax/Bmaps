/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import bes.max.mir.VectorFeature
import bes.max.mir.graphics.PoiIconPages
import kotlin.math.*

internal const val POI_CANDIDATES = 2048

internal data class MapVectorPoi(
    val category: String,
    val point: MapPoint,
    val opacity: Float,
    val feature: VectorFeature? = null,
)

// Use a stable spatial sample only when the visible set exceeds the candidate budget.
internal class PoiCandidates {
    private class Candidate(val poi: MapVectorPoi, val order: Int) : Comparable<Candidate> {
        private val rank = poi.point.hashCode() * -1640531527

        override fun compareTo(other: Candidate): Int {
            val result = rank.compareTo(other.rank)
            if (result != 0) return result
            return compareValuesBy(poi, other.poi, { it.point.x }, { it.point.y }, { it.category })
        }
    }

    private val kept = MarkerHeap<Candidate>(POI_CANDIDATES)
    private var order = 0

    fun offer(poi: MapVectorPoi) = kept.offer(Candidate(poi, order++))

    val entries get() = kept.entries.sortedBy { it.order }.map { it.poi }
}

internal data class PlacedVectorPoi(val poi: MapVectorPoi, val draw: MirGraphicsQuad) {
    fun contains(x: Float, y: Float): Boolean {
        val xy = draw.xy
        if (!(x >= xy[0] && x < xy[2] && y >= xy[1] && y < xy[5])) return false
        val uv = requireNotNull(draw.uv)
        val u = uv[0] + (uv[2] - uv[0]) * ((x - xy[0]) / (xy[2] - xy[0]))
        val v = uv[1] + (uv[5] - uv[1]) * ((y - xy[1]) / (xy[5] - xy[1]))
        fun texel(value: Float, start: Float, end: Float, size: Int) =
            (value * size).toInt().coerceIn((start * size + .5f).toInt(), (end * size + .5f).toInt() - 1)
        val col = texel(u, uv[0], uv[2], draw.image.width)
        val row = texel(v, uv[1], uv[5], draw.image.height)
        return draw.image.rgba[(row * draw.image.width + col) * 4 + 3] != 0.toByte()
    }
}

@Composable
internal fun projectedVectorPois(
    pois: List<MapVectorPoi>,
    camera: MapCameraSnapshot,
    labels: List<MirGraphicsQuad>,
    enabledCategories: Set<String>? = null,
    scale: Float = 1f,
): List<PlacedVectorPoi> {
    val pages = remember { vectorPoiPages() }
    val pixels = LocalDensity.current.density * 18f * scale
    return remember(pois, camera, labels, enabledCategories, pixels, pages) {
        vectorPoiDraws(pois, camera, labels, enabledCategories, pixels, pages)
    }
}

internal fun vectorPoiDraws(
    pois: List<MapVectorPoi>,
    camera: MapCameraSnapshot,
    labels: List<MirGraphicsQuad>,
    enabledCategories: Set<String>?,
    pixels: Float,
    pages: PoiIconPages,
): List<PlacedVectorPoi> {
    if (!pixels.isFinite() || pixels <= 0f || pois.isEmpty() || enabledCategories?.isEmpty() == true) {
        return emptyList()
    }
    val half = pixels.coerceIn(8f, 64f) / 2f
    val viewport = Rect(0f, 0f, camera.layout.width.toFloat(), camera.layout.height.toFloat())
    val occupied = labels.filter { it.opacity > 0f }.mapTo(mutableListOf()) {
        val xy = it.xy
        Rect(minOf(xy[0], xy[2], xy[4], xy[6]), minOf(xy[1], xy[3], xy[5], xy[7]),
            maxOf(xy[0], xy[2], xy[4], xy[6]), maxOf(xy[1], xy[3], xy[5], xy[7]))
    }
    // Equal-size icon centres less than one cell apart can only collide in adjacent cells.
    val cell = half * 2f + 2f
    val stride = (viewport.width / cell).toInt() + 3
    val icons = mutableMapOf<Int, Rect>()
    val visible = mutableListOf<PlacedVectorPoi>()
    var eligible = 0
    for (poi in pois) {
        if (enabledCategories != null && poi.category !in enabledCategories) continue
        if (!poi.opacity.isFinite() || poi.opacity <= 0f || poi.opacity > 1f) continue
        val center = camera.screenPosition(poi.point)
        if (!viewport.contains(center)) continue
        if (++eligible > POI_CANDIDATES) break
        val bounds = Rect(center.x - half, center.y - half, center.x + half, center.y + half)
        val padded = bounds.inflate(2f)
        if (occupied.any(padded::overlaps)) continue
        val slot = (center.y / cell).toInt() * stride + (center.x / cell).toInt()
        if (icons.overlapsNeighbor(slot, stride, padded)) continue
        val xy = floatArrayOf(bounds.left, bounds.top, bounds.right, bounds.top,
            bounds.right, bounds.bottom, bounds.left, bounds.bottom)
        if (camera.pyramid.contentBounds != null && (0..6 step 2).any { i ->
                camera.contentPoint(xy[i].toDouble(), xy[i + 1].toDouble()) == null
            }) continue
        val region = pages.region(poi.category)
        val uv = floatArrayOf(region.left, region.top, region.right, region.top,
            region.right, region.bottom, region.left, region.bottom)
        visible.add(PlacedVectorPoi(poi, MirGraphicsQuad(region.image, xy, poi.opacity, uv)))
        icons[slot] = bounds
    }
    return visible
}

private fun Map<Int, Rect>.overlapsNeighbor(slot: Int, stride: Int, bounds: Rect): Boolean {
    for (row in -1..1) for (column in -1..1) {
        val neighbor = get(slot + row * stride + column) ?: continue
        if (bounds.overlaps(neighbor)) return true
    }
    return false
}

internal data class PoiGrid(val width: Double, val height: Double)

internal fun MapCameraSnapshot.poiGrid(): PoiGrid {
    // Keep cells fixed in map space while the camera pans. Quantize spans to avoid drift.
    fun step(span: Double) = if (span > 0 && span.isFinite()) 2.0.pow(round(log2(span)) - 3) else 1.0
    return PoiGrid(step(visibleWindow.right - visibleWindow.left), step(visibleWindow.bottom - visibleWindow.top))
}

internal fun preparePois(grid: PoiGrid, collect: ((MapVectorPoi) -> Unit) -> Unit): List<MapVectorPoi>? {
    val points = ArrayList<MapVectorPoi>()
    val limit = POI_CANDIDATES * 8
    collect { if (points.size <= limit) points.add(it) }
    return if (points.size > limit) null else grid.order(points)
}

internal fun distributedPois(pois: List<MapVectorPoi>, camera: MapCameraSnapshot) = camera.poiGrid().order(pois)

private fun PoiGrid.order(pois: List<MapVectorPoi>): List<MapVectorPoi> {
    if (pois.size < 2) return pois
    val groups = pois.groupBy {
        floor(it.point.x / width).toLong() to floor(it.point.y / height).toLong()
    }
    val iterators = groups.entries.sortedWith(compareBy({ it.key.second }, { it.key.first })).map { (cell, items) ->
        val x = cell.first + .5
        val y = cell.second + .5
        items.sortedWith(compareBy<MapVectorPoi> {
            val dx = it.point.x / width - x
            val dy = it.point.y / height - y
            dx*dx + dy*dy
        }.thenBy { it.point.x }.thenBy { it.point.y }.thenBy { it.category }).iterator()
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
