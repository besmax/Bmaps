/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ColorRamp
import kotlin.math.ceil
import kotlin.math.floor

/**
 * One projected sample in the output coordinate system.
 * @property x Horizontal position in pixels from the left.
 * @property y Vertical position in pixels from the top.
 * @property weight Nonnegative contribution at the kernel center.
 */
data class HeatPoint(val x: Double, val y: Double, val weight: Double = 1.0) {
    init { require(x.isFinite() && y.isFinite() && weight.isFinite() && weight >= 0.0) }
}

/**
 * Bounded, deterministic density rasterizer for a worker thread.
 * @param radiusPx Kernel radius in physical pixels, up to 1024.
 * @param peak Positive accumulated weight mapped to 1.0. Use the same value across tiles.
 * @param ramp Palette evaluated over normalized density in 0..1. Empty pixels stay transparent.
 */
class Heatmap(private val radiusPx: Double, private val peak: Double, private val ramp: ColorRamp) {
    init {
        require(radiusPx > 0.0 && radiusPx <= 1024.0 && peak.isFinite() && peak > 0.0)
    }

    /**
     * Renders [points] into [width] by [height] pixels, including contributions from outside.
     * Each kernel is max(0, 1 − squared distance / squared radius) squared.
     * Supply points within one radius of the output. Limits are 2,097,152 pixels,
     * 1,000,000 samples and 32 million candidate pixel visits per call.
     */
    fun render(width: Int, height: Int, points: List<HeatPoint>): TextureImage {
        require(width in 1..65535 && height in 1..65535 && width.toLong()*height <= 2_097_152)
        require(points.size <= 1_000_000)
        val density = DoubleArray(width*height)
        var remaining = 32_000_000
        for (point in points) {
            if (point.weight == 0.0) continue
            val left = ceil(point.x-radiusPx-.5).toInt().coerceAtLeast(0)
            val top = ceil(point.y-radiusPx-.5).toInt().coerceAtLeast(0)
            val right = floor(point.x+radiusPx-.5).toInt().coerceAtMost(width-1)
            val bottom = floor(point.y+radiusPx-.5).toInt().coerceAtMost(height-1)
            if (right < left || bottom < top) continue
            remaining -= (right-left+1)*(bottom-top+1)
            require(remaining >= 0) { "Heatmap work budget exceeded" }
            for (y in top..bottom) {
                val dy = (y+.5-point.y)/radiusPx
                for (x in left..right) {
                    val dx = (x+.5-point.x)/radiusPx
                    val k = 1.0 - dx*dx - dy*dy
                    if (k > 0.0) density[y*width+x] += point.weight*k*k
                }
            }
        }
        val rgba = ByteArray(width*height*4)
        for (i in density.indices) {
            if (density[i] == 0.0) continue
            val color = ramp.colorAt((density[i]/peak).coerceAtMost(1.0))
            val alpha = color ushr 24
            for (c in 0..2) {
                val channel = (color ushr (16-8*c)) and 255
                rgba[4*i+c] = ((channel*alpha+127)/255).toByte()
            }
            rgba[4*i+3] = alpha.toByte()
        }
        return TextureImage(width,height,rgba)
    }
}
