/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * A tinted box blur behind a flattened image. Zero offset produces a glow.
 * @property radius Blur radius in physical pixels, 0..64.
 * @property colorArgb Straight shadow color and intensity.
 * @property dx Horizontal displacement in pixels, -512..512.
 * @property dy Vertical displacement in pixels, -512..512.
 */
data class LayerDecoration(val radius: Int, val colorArgb: Int, val dx: Int = 0, val dy: Int = 0) {
    init { require(radius in 0..64 && dx in -512..512 && dy in -512..512) }
}

/**
 * Artwork with transparent sampling margins and the original selection footprint.
 * @property image Expanded result. Place its top left at the source origin minus [left] and [top].
 * @property left Source origin inside the image in pixels from the left.
 * @property top Source origin inside the image in pixels from the top.
 */
class DecoratedImage internal constructor(val image: SceneImage, val left: Int, val top: Int) {
    /** Tests pixel [x], [y] against masked content, excluding the halo. */
    fun hit(x: Int, y: Int): Boolean = image.hit(
        x + .5 - image.width*.5, y + .5 - image.height*.5, maxOf(image.width, image.height).toDouble(),
    )
}

/**
 * Applies [mask] in source pixels before generating [effect]. Reuse the result across frames.
 * If the expanded image exceeds [pixelBudget] (up to two million pixels), keep only masked content.
 */
fun SceneImage.decorate(
    effect: LayerDecoration, mask: AlphaMask? = null, pixelBudget: Int = 2_000_000,
): DecoratedImage {
    require(pixelBudget in 1..2_000_000)
    val radius = effect.radius
    val left = maxOf(0, radius-effect.dx)
    val top = maxOf(0, radius-effect.dy)
    val w = width + left + maxOf(0, radius+effect.dx)
    val h = height + top + maxOf(0, radius+effect.dy)
    val skip = w.toLong()*h > pixelBudget || effect.colorArgb ushr 24 == 0
    if (skip && mask == null) return DecoratedImage(this, 0, 0)
    val pixels = copyRgba()
    if (mask != null) for (y in 0 until height) for (x in 0 until width) {
        val i = (y*width+x)*4
        val alpha = ((pixels[i+3].toInt() and 255)*mask.alphaAt(x,y)+127)/255
        if (alpha == 0) pixels.fill(0, i, i+4)
        pixels[i+3] = alpha.toByte()
    }
    if (skip) return DecoratedImage(SceneImage(width, height, pixels), 0, 0)
    val sums = IntArray(w*h)
    val output = ByteArray(w*h*4)
    val hits = ByteArray(w*h)
    for (y in 0 until height) for (x in 0 until width) {
        val i = (y*width+x)*4
        val dst = (y+top)*w+x+left
        pixels.copyInto(output, dst*4, i, i+4)
        hits[dst] = pixels[i+3]
        sums[dst + effect.dy*w + effect.dx] = pixels[i+3].toInt() and 255
    }
    val line = IntArray(maxOf(w,h))
    fun blur(start: Int, stride: Int, length: Int) {
        var sum = 0
        for (i in -radius until length) {
            if (i+radius < length) sum += sums[start+(i+radius)*stride]
            if (i > radius) sum -= sums[start+(i-radius-1)*stride]
            if (i >= 0) line[i] = sum
        }
        for (i in 0 until length) sums[start+i*stride] = line[i]
    }
    for (y in 0 until h) blur(y*w, 1, w)
    for (x in 0 until w) blur(x, w, h)
    val divisor = (2*radius+1)*(2*radius+1)*255
    for (i in sums.indices) {
        val shadow = (sums[i]*(effect.colorArgb ushr 24)+divisor/2)/divisor
        val alpha = hits[i].toInt() and 255
        val behind = (shadow*(255-alpha)+127)/255
        val total = alpha+behind
        if (behind == 0) continue
        for (channel in 0..2) {
            val tint = (effect.colorArgb ushr (16-8*channel)) and 255
            val index = i*4+channel
            val value = output[index].toInt() and 255
            output[index] = ((value*alpha + tint*behind + total/2)/total).toByte()
        }
        output[i*4+3] = total.toByte()
    }
    return DecoratedImage(SceneImage(w, h, output, hits), left, top)
}
