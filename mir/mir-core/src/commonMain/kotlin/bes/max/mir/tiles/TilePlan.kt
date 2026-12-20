/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import kotlin.math.*

internal expect fun tilePlan(input: DoubleArray, output: DoubleArray, work: IntArray): Int
internal expect fun tileThread(): Any

internal data class Cell(
    val layer: LayerId,
    val target: TileTarget,
    val bounds: SceneBounds,
    val clips: List<SceneBounds>,
)

internal data class Plan(val cells: List<Cell>, val limited: Boolean, val pages: List<Page> = emptyList())

private fun validAxis(size: Long, step: Int, first: Long, origin: Double, scale: Double): Boolean {
    if (size !in 1..(1L shl 52) || step !in 1..65535 || first > Long.MAX_VALUE - (size - 1) / step) return false
    val end = origin + size * scale
    return end.isFinite() && end > origin && scale >= max(origin.ulp, end.ulp)
}

internal fun TileLayer.valid() = id.value.isNotBlank() && sourceId.isNotBlank() &&
    cost.maxReadBytes > 0 && cost.readScratchBytes >= 0 && cost.paintScratchBytes >= 0 &&
    levels.isNotEmpty() && levels.zipWithNext().all { (a,b) -> a.id < b.id && a.unitsPerPixel > b.unitsPerPixel } &&
    levels.all {
        it.id in 0..63 && it.unitsPerPixel.isFinite() && it.unitsPerPixel > 0 &&
            validAxis(it.widthPx, it.tileWidth, it.firstColumn, it.origin.x, it.unitsPerPixel) &&
            validAxis(it.heightPx, it.tileHeight, it.firstRow, it.origin.y, it.unitsPerPixel)
    }

internal fun TileLayer.visible(
    level: TileLevel, view: SceneViewport, work: IntArray,
): List<Cell>? = with(level) {
    if (coverage.isEmpty()) return emptyList()
    if (coverage.size > work[0]) return null
    val camera = view.camera
    val head = doubleArrayOf(
        widthPx.toDouble(), heightPx.toDouble(), tileWidth.toDouble(), tileHeight.toDouble(),
        unitsPerPixel, origin.x, origin.y, camera.centerX, camera.centerY,
        view.width * .5 / camera.pixelsPerUnit, view.height * .5 / camera.pixelsPerUnit,
        camera.clockwiseDegrees % 360 * PI / 180,
    )
    val input = head.copyOf(head.size + coverage.size * 4)
    coverage.forEachIndexed { index, box ->
        val start = head.size + index * 4
        input[start] = box.left
        input[start + 1] = box.top
        input[start + 2] = box.right
        input[start + 3] = box.bottom
    }
    val maximum = work[0] * 6
    var output = DoubleArray(minOf(maximum, 6 * 256))
    var count = tilePlan(input, output, work)
    while (count == -2 && work[0] > 0 && output.size < maximum) {
        output = DoubleArray(minOf(maximum, output.size * 4))
        count = tilePlan(input, output, work)
    }
    if (count < 0) return null
    val regions = mutableMapOf<TileAddress, MutableList<SceneBounds>>()
    repeat(count) {
        val i = it * 6
        val key = TileAddress(id, firstColumn + output[i].toLong(), firstRow + output[i+1].toLong())
        regions.getOrPut(key) { mutableListOf() }.add(SceneBounds(output[i+2], output[i+3], output[i+4], output[i+5]))
    }
    regions.map { (address, clips) ->
        val x = (address.column - firstColumn) * tileWidth
        val y = (address.row - firstRow) * tileHeight
        val w = minOf(widthPx - x, tileWidth.toLong()).toInt()
        val h = minOf(heightPx - y, tileHeight.toLong()).toInt()
        val box = SceneBounds(
            origin.x + x * unitsPerPixel, origin.y + y * unitsPerPixel,
            origin.x + (x+w) * unitsPerPixel, origin.y + (y+h) * unitsPerPixel,
        )
        Cell(this@visible.id, TileTarget(address, w, h, w, h, cost.paintScratchBytes), box, clips)
    }
}

internal fun planTiles(
    layers: List<TileLayer>, order: List<TilePlacement>, view: SceneViewport, limits: TileLimits,
    previous: Map<LayerId, Int> = emptyMap(), work: IntArray = intArrayOf(limits.maxPlanWork),
): Plan {
    val byId = layers.associateBy { it.id }
    val cells = mutableListOf<Cell>()
    val camera = view.camera
    for (placement in order) {
        if (placement.opacity == 0f) continue
        val layer = byId.getValue(placement.id)
        val level = layer.levels.filter { placement.forcedLevel == null || placement.forcedLevel == it.id }
            .minWith(compareBy<TileLevel> {
                abs(log2(camera.pixelsPerUnit) + log2(it.unitsPerPixel)) -
                    if (previous[layer.id] == it.id) 0.15 else 0.0
            }.thenByDescending { it.id })
        cells += layer.visible(level, view, work) ?: return Plan(emptyList(), true)
    }
    return Plan(cells.sortedBy {
        val b = it.bounds
        hypot((b.left + b.right) * .5 - camera.centerX, (b.top + b.bottom) * .5 - camera.centerY)
    }, false)
}
