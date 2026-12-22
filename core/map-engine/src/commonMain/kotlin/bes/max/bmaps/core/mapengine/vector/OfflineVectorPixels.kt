/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.overlay.coverage
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.mir.VectorMesh
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

internal val vectorBase = MirPixels(1, 1, byteArrayOf(245.toByte(), 243.toByte(), 234.toByte(), -1))

/** Flatten opaque paints once for overviews, translucent layers and dense tiles. */
internal fun VectorMesh.offlinePixels(): MirPixels? {
    if (pixels != 512) return null
    val rgba = ByteArray(pixels * pixels * 4) { vectorBase.rgba[it % 4] }
    // Visit opaque paints front to back. Each filled pixel links to the next free one.
    val next = IntArray(pixels * pixels + 1) { it }
    fun free(start: Int): Int {
        var index = start
        while (next[index] != index) {
            next[index] = next[next[index]]
            index = next[index]
        }
        return index
    }
    fun edge(value: Float) = ceil(value - .5f).toInt().coerceIn(0, pixels)
    for (i in size - 1 downTo 0) {
        val color = color(i)
        if ((color ushr 24) != 255 || coverage(i) != 1f) return null
        val top = edge(minOf(y(i, 0), y(i, 1), y(i, 2)))
        val end = edge(maxOf(y(i, 0), y(i, 1), y(i, 2)))
        for (row in top until end) {
            val base = row * pixels
            if (free(base) >= base + pixels) continue
            var left = pixels
            var right = 0
            val center = row + .5f
            for (a in 0..2) {
                val b = (a + 1) % 3
                val ya = y(i, a)
                val yb = y(i, b)
                if ((ya > center) == (yb > center)) continue
                val u = (center - ya) / (yb - ya)
                val col = edge(x(i, a) + (x(i, b) - x(i, a)) * u)
                left = min(left, col)
                right = max(right, col)
            }
            var index = free(base + left)
            while (index < base + right) {
                val offset = index * 4
                rgba[offset] = (color ushr 16).toByte()
                rgba[offset + 1] = (color ushr 8).toByte()
                rgba[offset + 2] = color.toByte()
                next[index] = free(index + 1)
                index = next[index]
            }
        }
    }
    return MirPixels(pixels, pixels, rgba)
}
