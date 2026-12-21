/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.ceil

/**
 * Single-owner, monochrome vector artwork. Reuse an instance for repeated markers.
 * @param contours Closed polygons in a unit square, with y increasing downwards.
 * The even-odd rule cuts holes regardless of winding. Construction snapshots up to 4096 vertices.
 */
class VectorIcon(contours: List<List<ScenePoint>>) {
    private val paths = contours.map { it.toList() }
    private var cached: SceneImage? = null
    private var tint = 0

    init {
        require(paths.isNotEmpty() && paths.sumOf { it.size.toLong() } <= 4096)
        for (path in paths) require(path.size >= 3 && path.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 })
    }

    /**
     * Rasterizes at [sizePx] physical pixels per side, 1..512, with straight [colorArgb].
     * Reuses the last size and tint. Apply rotation on the marker to preserve image residency.
     */
    fun image(sizePx: Int, colorArgb: Int): SceneImage {
        require(sizePx in 1..512)
        cached?.let { if (it.width == sizePx && tint == colorArgb) return it }
        val pixels = ByteArray(sizePx * sizePx * 4)
        val samples = sizePx * 4
        val crossings = mutableListOf<Double>()
        for (row in 0 until samples) {
            crossings.clear()
            val y = (row + .5) / samples
            for (path in paths) {
                var a = path.last()
                for (b in path) {
                    if ((a.y > y) != (b.y > y)) crossings.add(a.x + (y-a.y)*(b.x-a.x)/(b.y-a.y))
                    a = b
                }
            }
            crossings.sort()
            for (i in crossings.indices step 2) {
                val start = ceil(crossings[i]*samples - .5).toInt()
                val end = ceil(crossings[i+1]*samples - .5).toInt()
                for (x in start until end) {
                    val offset = (row/4*sizePx + x/4)*4 + 3
                    pixels[offset]++
                }
            }
        }
        for (i in pixels.indices step 4) {
            val alpha = (pixels[i+3]*(colorArgb ushr 24)+8)/16
            if (alpha == 0) { pixels[i+3] = 0; continue }
            pixels[i] = (colorArgb ushr 16).toByte()
            pixels[i+1] = (colorArgb ushr 8).toByte()
            pixels[i+2] = colorArgb.toByte()
            pixels[i+3] = alpha.toByte()
        }
        return SceneImage(sizePx, sizePx, pixels).also {
            cached = it
            tint = colorArgb
        }
    }
}
