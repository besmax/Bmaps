/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.overlay

import bes.max.bmaps.core.mapengine.graphics.MirPixels
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal const val MARKER_SIDE = 128

/** Small CPU artwork prepared once. Each snapshot becomes one native premultiplied texture. */
internal class MarkerRaster(val size: Int) {
    private val rgba = ByteArray(size * size * 4)
    private val mask = ByteArray(size * size)

    fun finish() = MapMarkerImage(MirPixels(size, size, rgba), mask)

    inline fun paint(layer: (x: Float, y: Float, index: Int) -> Unit) {
        for (y in 0 until size) for (x in 0 until size) layer(x + .5f, y + .5f, y * size + x)
    }

    /** Source-over in premultiplied channels. Shadows deliberately leave the picking mask unchanged. */
    fun over(index: Int, argb: Int, amount: Float = 1f, pick: Boolean = true) {
        if (amount <= 0f || argb == 0) return
        val coverage = amount.coerceAtMost(1f)
        val a = ((argb ushr 24) * coverage).roundToInt()
        if (a == 0) return
        fun union(dst: Byte) = (((dst.toInt() and 255) * (255 - a) + 127) / 255)
        val i = index * 4
        for (c in 0..2) {
            val src = argb ushr (16 - 8 * c) and 255
            rgba[i + c] = ((src * coverage).roundToInt() + union(rgba[i + c])).toByte()
        }
        rgba[i + 3] = (a + union(rgba[i + 3])).toByte()
        if (pick) mask[index] = (a + union(mask[index])).toByte()
    }

    // The white rim and photo cover disjoint subpixels. Two source-over passes would leave a seam.
    fun framed(index: Int, outer: Float, inner: Float, color: Int) {
        val white = (outer - inner).coerceAtLeast(0f) * 255f
        fun channel(shift: Int) = (white + inner * (color ushr shift and 255)).roundToInt()
        over(index, (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0))
    }

    fun shadow(index: Int, distance: Float, opacity: Float = 1f) {
        val strength = (1f - distance / 7f).coerceIn(0f, 1f)
        over(index, 0x48060916, strength * strength * opacity, pick = false)
    }
}

internal fun coverage(distance: Float) = (.5f - distance).coerceIn(0f, 1f)

internal fun rounded(x: Float, y: Float, halfWidth: Float, halfHeight: Float, radius: Float): Float {
    val dx = abs(x) - halfWidth + radius
    val dy = abs(y) - halfHeight + radius
    return hypot(maxOf(dx, 0f), maxOf(dy, 0f)) + minOf(maxOf(dx, dy), 0f) - radius
}

/** Circular crown with straight sides tangent to the circle and meeting at the bottom anchor. */
internal fun pinDistance(x: Float, y: Float): Float {
    val dy = y - 49f
    val radius = 42f
    val height = 79f
    val normalY = radius / height
    val normalX = sqrt(1f - normalY * normalY)
    return if (dy * normalX <= abs(x) * normalY) hypot(x, dy) - radius
    else abs(x) * normalX + (dy - height) * normalY
}

internal fun renderMarkerPhoto(
    image: MapMarkerImage?, shape: MapPhotoShape, border: Float, shadow: Boolean, corner: Float, fit: Boolean,
): MapMarkerImage {
    val target = MarkerRaster(MARKER_SIDE)
    val pin = shape == MapPhotoShape.PIN
    val radius = if (pin) 42f else 56f
    val round = when (shape) {
        MapPhotoShape.CIRCLE, MapPhotoShape.PIN -> radius
        MapPhotoShape.ROUNDED -> radius * 2 * corner
        MapPhotoShape.SQUARE -> 0f
    }
    fun outer(x: Float, y: Float) =
        if (pin) pinDistance(x, y) else rounded(x, y - 64f, radius, radius, round)

    target.paint { px, py, i ->
        val x = px - 64f
        val y = py - if (pin) 49f else 64f
        val edge = outer(x, py)
        val inner = radius - border
        val clip = rounded(x, y, inner, inner, maxOf(0f, round - border))
        if (shadow && edge >= 0f) target.shadow(i, outer(x, py - 2f))
        if (edge < .5f) {
            val color = if (clip < .5f) thumbnail(image, x, y, inner, fit) else 0
            target.framed(i, coverage(edge), coverage(clip), color)
        }
    }
    return target.finish()
}

private fun thumbnail(image: MapMarkerImage?, x: Float, y: Float, half: Float, fit: Boolean): Int {
    if (image == null) {
        val u = x / half
        val v = y / half
        return when {
            hypot(u - .34f, v + .35f) < .16f -> 0xffffe8a3.toInt()
            v > abs(u - .42f) * .75f - .04f -> 0xff357b7b.toInt()
            v > abs(u + .28f) - .32f -> 0xff549ca1.toInt()
            else -> 0xffd0e7eb.toInt()
        }
    }
    val extent = if (fit) maxOf(image.width, image.height) else minOf(image.width, image.height)
    val scale = extent / (2f * half)
    val u = x * scale + image.width * .5f
    val v = y * scale + image.height * .5f
    if (fit && (u < 0 || v < 0 || u >= image.width || v >= image.height)) return 0
    return image.sample(u - .5f, v - .5f)
}

private fun MapMarkerImage.sample(x: Float, y: Float): Int {
    val fx = x.coerceIn(0f, width - 1f)
    val fy = y.coerceIn(0f, height - 1f)
    val x0 = fx.toInt()
    val y0 = fy.toInt()
    val x1 = minOf(x0 + 1, width - 1)
    val y1 = minOf(y0 + 1, height - 1)
    fun value(x: Int, y: Int, c: Int) = pixels.rgba[(y * width + x) * 4 + c].toInt() and 255
    fun row(y: Int, c: Int): Float {
        val left = value(x0, y, c)
        return left + (value(x1, y, c) - left) * (fx - x0)
    }
    fun channel(c: Int): Int {
        val top = row(y0, c)
        return (top + (row(y1, c) - top) * (fy - y0)).roundToInt()
    }
    return (channel(3) shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
}

private data class Thumbnail(val x: Float, val y: Float, val half: Float, val angle: Float)

private fun thumbnailPose(layout: MapPhotoLayout, index: Int, size: Int): Thumbnail {
    val step = index - (size - 1) * .5f
    return when (layout) {
        MapPhotoLayout.GRID -> Thumbnail(52f + 88f * (index % 2), 52f + 88f * (index / 2), 42f, 0f)
        MapPhotoLayout.STACK -> Thumbnail(96f + step * 9f, 96f + step * 8f, 60f, step * .12f)
        MapPhotoLayout.FAN -> {
            val t = step / maxOf(1f, (size - 1) * .5f)
            Thumbnail(96f + 44f * t, 89f + 18f * t * t, 39f, t * .34f)
        }
    }
}

internal fun renderMarkerGroup(
    images: List<MapMarkerImage?>, layout: MapPhotoLayout, count: Int,
): MapMarkerImage {
    val target = MarkerRaster(192)
    val size = maxOf(1, images.size)
    for (index in 0 until size) {
        val image = images.getOrNull(index)
        val pose = thumbnailPose(layout, index, size)
        val c = cos(pose.angle)
        val s = sin(pose.angle)
        val inner = pose.half - 3.5f
        target.paint { px, py, i ->
            val x = (px - pose.x) * c + (py - pose.y) * s
            val y = (py - pose.y) * c - (px - pose.x) * s
            val dist = rounded(x, y, pose.half, pose.half, 10f)
            if (dist >= 0f) target.shadow(i, rounded(x, y - 2f, pose.half, pose.half, 10f))
            if (dist < .5f) {
                val clip = coverage(dist + 3.5f)
                val color = if (clip > 0f) thumbnail(image, x, y, inner, false) else 0
                target.framed(i, coverage(dist), clip, color)
            }
        }
    }
    if (count > 1) target.badge(count)
    return target.finish()
}
