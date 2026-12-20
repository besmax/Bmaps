/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import bes.max.mir.graphics.TextureImage
import kotlin.math.*

internal data class Fragment(val box: SceneBounds, val clip: SceneBounds)

internal class Page(val cells: List<Cell>, val level: TileLevel, val sample: Int) {
    val layer = cells.first().layer
    val key by lazy { cells.toSet() }
    val bounds = SceneBounds(
        cells.minOf { it.bounds.left }, cells.minOf { it.bounds.top },
        cells.maxOf { it.bounds.right }, cells.maxOf { it.bounds.bottom },
    )
    private val firstX = cells.minOf { it.target.address.column }
    private val firstY = cells.minOf { it.target.address.row }
    private val strideX = (level.tileWidth + sample - 1) / sample
    private val strideY = (level.tileHeight + sample - 1) / sample
    private fun x(cell: Cell) = ((cell.target.address.column - firstX) * strideX).toInt()
    private fun y(cell: Cell) = ((cell.target.address.row - firstY) * strideY).toInt()
    val width = cells.maxOf { x(it) + it.target.outputWidth }
    val height = cells.maxOf { y(it) + it.target.outputHeight }
    val size = width.toLong() * height * 4
    // A partial edge can have a different world pitch after rounding its texel count.
    // Split only at pitch changes and give each region its own affine UV transform.
    val fragments by lazy {
        cells.groupBy {
            val t = it.target
            t.sourceWidth.toDouble() / t.outputWidth to t.sourceHeight.toDouble() / t.outputHeight
        }.flatMap { (pitch, group) ->
            val cell = group.first()
            val dx = pitch.first * level.unitsPerPixel
            val dy = pitch.second * level.unitsPerPixel
            val l = cell.bounds.left - x(cell) * dx
            val t = cell.bounds.top - y(cell) * dy
            val box = if (group.size == cells.size) bounds else SceneBounds(l, t, l + width * dx, t + height * dy)
            merge(group.flatMap { it.clips }).map { Fragment(box, it) }
        }
    }
    var ready: TextureImage? = null
    var members = 0

    fun image(work: TileWork) = if (cells.size == 1) work.images[cells.first().output] else ready

    fun assemble(parts: List<Pair<Cell, TextureImage>>): TextureImage {
        val pixels = ByteArray(size.toInt())
        for ((cell, part) in parts) {
            val stride = part.width * 4
            repeat(part.height) { row ->
                val offset = ((y(cell) + row) * width + x(cell)) * 4
                part.rgba.copyInto(pixels, offset, row * stride, (row + 1) * stride)
            }
        }
        return TextureImage(width, height, pixels)
    }
}

private fun merge(rects: List<SceneBounds>): List<SceneBounds> {
    val rows = mutableListOf<SceneBounds>()
    for (r in rects.sortedWith(compareBy({ it.top }, { it.left }))) {
        val last = rows.lastOrNull()
        if (last != null && last.top == r.top && last.bottom == r.bottom && last.right == r.left)
            rows[rows.lastIndex] = last.copy(right = r.right)
        else rows += r
    }
    val regions = mutableListOf<SceneBounds>()
    for (r in rows.sortedWith(compareBy({ it.left }, { it.top }))) {
        val last = regions.lastOrNull()
        if (last != null && last.left == r.left && last.right == r.right && last.bottom == r.top)
            regions[regions.lastIndex] = last.copy(bottom = r.bottom)
        else regions += r
    }
    return regions
}

private fun pages(cells: List<Cell>, level: TileLevel, sample: Int): List<Page> {
    val span = min(32, if (sample >= 16) sample / 2 else sample)
    val scaled = cells.map { cell ->
        val target = cell.target
        cell.copy(target = target.copy(
            outputWidth = (target.sourceWidth + sample - 1) / sample,
            outputHeight = (target.sourceHeight + sample - 1) / sample,
        ))
    }
    return scaled.groupBy {
        val key = it.target.address
        (key.column - level.firstColumn) / span to (key.row - level.firstRow) / span
    }.values.map { Page(it, level, sample) }
}

internal fun admit(
    layers: List<TileLayer>, order: List<TilePlacement>, view: SceneViewport, limits: TileLimits,
    previous: Map<LayerId, Int>,
): Plan {
    val work = intArrayOf(limits.maxPlanWork)
    val raw = planTiles(layers, order, view, limits, previous, work)
    if (raw.limited || raw.cells.isEmpty()) return raw
    val groups = raw.cells.groupBy { it.layer }.toMutableMap()
    val byId = layers.associateBy { it.id }
    val levels = groups.mapValues { (id, cells) ->
        byId.getValue(id).levels.single { it.id == cells.first().target.address.level }
    }.toMutableMap()
    val selected = groups.mapValues { (id, cells) -> pages(cells, levels.getValue(id), 1) }.toMutableMap()
    val cap = minOf(limits.maxUploadBytes, limits.maxVisibleBytes)
    while (true) {
        val all = selected.values.flatten()
        val size = all.sumOf { it.size }
        val extra = all.filter { it.cells.size > 1 }.sumOf { it.size }
        if (all.size <= limits.maxImages && all.sumOf { it.fragments.size } <= limits.maxDraws &&
            size <= cap && extra <= limits.maxDecodedBytes - size &&
            all.all { it.size <= Int.MAX_VALUE && (it.cells.size == 1 || it.size <= limits.maxWorkingBytes) && it.width <= 65535 && it.height <= 65535 }
        ) {
            val sorted = all.sortedBy { page ->
                val box = page.cells.first().bounds
                hypot((box.left+box.right)*.5-view.camera.centerX, (box.top+box.bottom)*.5-view.camera.centerY)
            }
            return Plan(sorted.flatMap { it.cells }, false, sorted)
        }
        val id = selected.filterValues { it.first().sample < 64 }
            .maxByOrNull { (_, pages) -> pages.sumOf { it.size } }?.key ?: return Plan(emptyList(), true)
        val layer = byId.getValue(id)
        val coarser = layer.levels.lastOrNull { it.id < levels.getValue(id).id }
        if (coarser != null && order.first { it.id == id }.forcedLevel == null && work[0] > 0) {
            val lower = layer.visible(coarser, view, work)
            if (!lower.isNullOrEmpty()) {
                levels[id] = coarser
                groups[id] = lower.sortedBy {
                    val b = it.bounds
                    hypot((b.left+b.right)*.5-view.camera.centerX, (b.top+b.bottom)*.5-view.camera.centerY)
                }
                selected[id] = pages(groups.getValue(id), coarser, 1)
                continue
            }
        }
        val sample = selected.getValue(id).first().sample * 2
        selected[id] = pages(groups.getValue(id), levels.getValue(id), sample)
    }
}
