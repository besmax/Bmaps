/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import bes.max.mir.graphics.TexturedQuad
import bes.max.mir.graphics.TextureImage
import kotlin.math.*

/** Encoded sRGB blend with source-over alpha. */
enum class LayerBlend {
    /** Premultiplied source over destination. */
    Normal,
    /** Multiply straight colors where both layers contribute. */
    Multiply,
    /** Complement of the product of the complementary straight colors. */
    Screen,
}

/**
 * Immutable viewport mask sampled at physical pixel centers with nearest filtering.
 * @param image Straight RGBA source. Only alpha is read.
 * @param center Rotation pivot and placement center in viewport pixels.
 * @param widthPx Positive projected width.
 * @param heightPx Positive projected height.
 * @param degrees Clockwise rotation in degrees.
 */
class AlphaMask(image: SceneImage, center: ScenePoint, widthPx: Double, heightPx: Double, degrees: Double = 0.0) {
    private val w = image.width
    private val h = image.height
    private val bytes = image.copyRgba()
    private val origin = center
    private val sx = w / widthPx
    private val sy = h / heightPx
    private val c = cos((degrees % 360) * PI / 180)
    private val s = sin((degrees % 360) * PI / 180)

    init {
        require(center.x.isFinite() && center.y.isFinite() && degrees.isFinite())
        require(widthPx.isFinite() && heightPx.isFinite() && sx.isFinite() && sy.isFinite() && sx > 0 && sy > 0)
    }

    /** Returns coverage in 0..255 at viewport pixel [x], [y]. */
    fun alphaAt(x: Int, y: Int): Int {
        val dx = x + .5 - origin.x
        val dy = y + .5 - origin.y
        val u = floor((dx*c + dy*s)*sx + w*.5).toInt()
        val v = floor((dy*c - dx*s)*sy + h*.5).toInt()
        return if (u in 0 until w && v in 0 until h) bytes[(v*w + u)*4 + 3].toInt() and 255 else 0
    }

    /** Returns the smallest enclosing integer rectangle as left, top, width and height. */
    val bounds: List<Int>

    init {
        val dx = (abs(c)*widthPx + abs(s)*heightPx)*.5
        val dy = (abs(s)*widthPx + abs(c)*heightPx)*.5
        val left = floor(center.x-dx)
        val top = floor(center.y-dy)
        val right = ceil(center.x+dx)
        val bottom = ceil(center.y+dy)
        require(left >= -8388608 && right <= 8388608 && top >= -8388608 && bottom <= 8388608)
        require((right-left)*(bottom-top) <= 2_000_000 && right > left && bottom > top)
        bounds = listOf(left.toInt(), top.toInt(), (right-left).toInt(), (bottom-top).toInt())
    }

    /** Returns black with sampled alpha inside [bounds]. Limited to two million pixels. */
    val coverage: SceneImage by lazy {
        val (left, top, width, height) = bounds
        val pixels = ByteArray(width*height*4)
        for (y in 0 until height) for (x in 0 until width)
            pixels[(y*width+x)*4+3] = alphaAt(left+x, top+y).toByte()
        SceneImage(width, height, pixels)
    }

    internal val quad by lazy {
        val (left, top, width, height) = bounds
        val l = left.toFloat()
        val t = top.toFloat()
        val r = l + width
        val b = t + height
        TexturedQuad(TextureImage(width, height, coverage.copyRgba()), floatArrayOf(l,t,r,t,r,b,l,b), 1f)
    }

}

/**
 * Isolates children before masking and blending the result.
 * @property opacity Final opacity in 0..1, applied once.
 * @property mask Optional viewport coverage.
 * @property blend Color operation against earlier draws.
 */
data class LayerComposition(
    val opacity: Double = 1.0,
    val mask: AlphaMask? = null,
    val blend: LayerBlend = LayerBlend.Normal,
) {
    init { require(opacity in 0.0..1.0) }
}

/**
 * A half-open interval of projected items or overlay quads. List parents before children.
 * @property first Inclusive start index.
 * @property end Exclusive end index.
 * @property composition Group operation.
 */
data class OverlayGroup(val first: Int, val end: Int, val composition: LayerComposition = LayerComposition()) {
    init { require(first in 0..end) }
}
