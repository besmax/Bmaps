/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint

/** One accepted axis-aligned sprite with normalized atlas coordinates. */
class PlacedPoi<T : PoiSymbol>(
    /** Original caller object. */
    val poi: T,
    /** Submitted screen quad, including its borrowed texture. */
    val draw: TexturedQuad,
) {
    /** Tests pixel coordinates [x] and [y] against nontransparent artwork in this frame. */
    fun contains(x: Float, y: Float): Boolean {
        val xy = draw.xy
        if (!(x >= xy[0] && x < xy[2] && y >= xy[1] && y < xy[5])) return false
        val uv = draw.uv ?: return false
        val u = uv[0] + (uv[2] - uv[0]) * ((x - xy[0]) / (xy[2] - xy[0]))
        val v = uv[1] + (uv[5] - uv[1]) * ((y - xy[1]) / (xy[5] - xy[1]))
        fun texel(value: Float, start: Float, end: Float, size: Int) =
            (value * size).toInt().coerceIn((start * size + .5f).toInt(), (end * size + .5f).toInt() - 1)
        val col = texel(u, uv[0], uv[2], draw.image.width)
        val row = texel(v, uv[1], uv[5], draw.image.height)
        return draw.image.rgba[(row * draw.image.width + col) * 4 + 3] != 0.toByte()
    }
}

private class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun overlaps(other: Box) = left < other.right && right > other.left && top < other.bottom && bottom > other.top
}

/**
 * Place [pois] in caller priority order in a [width] by [height] pixel viewport.
 * [pixels] is the common edge length clamped to 8–64. Visible [labels] reserve their bounding boxes.
 * [project] returns screen coordinates or null for invisible anchors. Optional [inside] must accept
 * every icon corner. Centers in occupied icon cells skip the 2,048 detailed checks.
 * Keep results with the submitted frame for picking. Resolve hits in reverse draw order.
 */
fun <T : PoiSymbol> PoiIconPages.placePois(
    pois: List<T>, width: Int, height: Int, pixels: Float, labels: List<TexturedQuad> = emptyList(),
    project: (T) -> ScenePoint?, inside: ((Float, Float) -> Boolean)? = null,
): List<PlacedPoi<T>> {
    if (!pixels.isFinite() || pixels <= 0f || pois.isEmpty() || width <= 0 || height <= 0) return emptyList()
    val half = pixels.coerceIn(8f, 64f) / 2f
    val occupied = labels.filter { it.opacity > 0f }.map {
        val xy = it.xy
        Box(minOf(xy[0], xy[2], xy[4], xy[6]), minOf(xy[1], xy[3], xy[5], xy[7]),
            maxOf(xy[0], xy[2], xy[4], xy[6]), maxOf(xy[1], xy[3], xy[5], xy[7]))
    }
    val cell = half * 2f + 2f
    val stride = (width / cell).toLong() + 3
    val icons = mutableMapOf<Long, Box>()
    val frame = mutableMapOf<Int, List<PoiIconRegion>>()
    val visible = mutableListOf<PlacedPoi<T>>()
    var eligible = 0
    for (poi in pois) {
        if (!poi.opacity.isFinite() || poi.opacity <= 0f || poi.opacity > 1f) continue
        val center = project(poi) ?: continue
        val x = center.x.toFloat()
        val y = center.y.toFloat()
        if (x < 0 || x >= width || y < 0 || y >= height) continue
        val slot = (y / cell).toLong() * stride + (x / cell).toLong()
        if (slot in icons) continue
        if (++eligible > POI_LIMIT) break
        val bounds = Box(x-half, y-half, x+half, y+half)
        val padded = Box(bounds.left-2, bounds.top-2, bounds.right+2, bounds.bottom+2)
        if (occupied.any(padded::overlaps)) continue
        if (icons.overlapsNeighbor(slot, stride, padded)) continue
        val xy = floatArrayOf(bounds.left, bounds.top, bounds.right, bounds.top,
            bounds.right, bounds.bottom, bounds.left, bounds.bottom)
        if (inside != null && (0..6 step 2).any { !inside(xy[it], xy[it+1]) }) continue
        val region = lookup(poi.icon, frame)
        val uv = floatArrayOf(region.left, region.top, region.right, region.top,
            region.right, region.bottom, region.left, region.bottom)
        visible.add(PlacedPoi(poi, TexturedQuad(region.image, xy, poi.opacity, uv)))
        icons[slot] = bounds
    }
    return visible
}

private fun Map<Long, Box>.overlapsNeighbor(slot: Long, stride: Long, bounds: Box): Boolean {
    for (row in -1..1) for (column in -1..1) {
        val neighbor = get(slot + row * stride + column) ?: continue
        if (bounds.overlaps(neighbor)) return true
    }
    return false
}
/**
 * Return contiguous texture runs for one non-overlapping [placePois] result.
 * Submit these quads together, preserving their identities for frame-based picking.
 * Combining independent placements here can change the stacking of overlapping icons.
 */
fun List<PlacedPoi<*>>.poiDrawsByPage(): List<TexturedQuad> =
    groupBy({ it.draw.image }, { it.draw }).values.flatten()
