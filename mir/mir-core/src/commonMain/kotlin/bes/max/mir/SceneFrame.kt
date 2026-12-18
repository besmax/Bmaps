/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.*

/** Owned straight-alpha RGBA8. Share the instance while its pixels remain unchanged. */
class SceneImage(val width: Int, val height: Int, rgba: ByteArray) {
    init { require(width > 0 && height > 0 && width.toLong() * height * 4L == rgba.size.toLong()) }
    private val bytes = rgba.copyOf()
    fun copyRgba(): ByteArray = bytes.copyOf()

    internal fun hit(x: Double, y: Double, size: Double): Boolean {
        val step = size / max(width, height)
        val col = floor(x / step + width * .5).toInt()
        val row = floor(y / step + height * .5).toInt()
        return col in 0 until width && row in 0 until height && bytes[(row * width + col) * 4 + 3] != 0.toByte()
    }
}

sealed interface SceneItem {
    val id: String
    val opacity: Double
}

/**
 * A nonpickable image in screen pixels. Draw at [center] with the given unrotated dimensions,
 * then rotate clockwise by [rotation] degrees about that center.
 */
data class ImageItem(
    override val id: String,
    override val opacity: Double,
    val image: SceneImage,
    val center: ScenePoint,
    val widthPx: Double,
    val heightPx: Double,
    val rotation: Double,
) : SceneItem

data class MarkerItem(
    override val id: String, val center: ScenePoint, val image: SceneImage, val sizePx: Double,
    val rotation: Double, override val opacity: Double, val detail: ClusterLod, val members: List<String>,
    val previousImage: SceneImage? = null, val imageMix: Double = 1.0,
    /** Leaf layer that owns this marker or cluster, for scoped content customization. */
    val layerId: String = "",
) : SceneItem

data class PathItem(
    override val id: String, val points: List<ScenePoint>, val colorArgb: Int, val widthPx: Double,
    val closed: Boolean, override val opacity: Double,
) : SceneItem

/** Drawing and picking always use the same snapshot, including animated geometry. */
class SceneFrame internal constructor(val viewport: SceneViewport, val items: List<SceneItem>) {
    fun pick(pixel: ScenePoint): String? {
        if (pixel.x < 0 || pixel.x >= viewport.width || pixel.y < 0 || pixel.y >= viewport.height) return null
        return items.lastOrNull { item ->
            item.opacity > 0 && when (item) {
                is ImageItem -> false
                is MarkerItem -> item.hit(pixel)
                is PathItem -> item.hit(pixel)
            }
        }?.id
    }
}

private fun MarkerItem.hit(pixel: ScenePoint): Boolean {
    if (sizePx <= 0.0) return false
    val a = (rotation % 360.0) * PI / 180.0
    val dx = pixel.x - center.x
    val dy = pixel.y - center.y
    val x = dx*cos(a) + dy*sin(a)
    val y = dy*cos(a) - dx*sin(a)
    return (imageMix > 0 && image.hit(x, y, sizePx)) ||
        (imageMix < 1 && previousImage?.hit(x, y, sizePx) == true)
}

private fun PathItem.hit(pixel: ScenePoint): Boolean {
    if (colorArgb ushr 24 == 0 || points.size < 2) return false
    var inside = false
    var a = if (closed) points.last() else points.first()
    for (i in (if (closed) 0 else 1)..points.lastIndex) {
        val b = points[i]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length = dx*dx + dy*dy
        val t = if (length == 0.0) 0.0 else
            (((pixel.x - a.x)*dx + (pixel.y - a.y)*dy) / length).coerceIn(0.0, 1.0)
        if (hypot(pixel.x - a.x - t*dx, pixel.y - a.y - t*dy) <= widthPx * .5) return true
        if (closed && (a.y > pixel.y) != (b.y > pixel.y) && pixel.x < a.x + dx*(pixel.y-a.y)/dy) inside = !inside
        a = b
    }
    return inside
}
