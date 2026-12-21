/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.*

/**
 * Owned straight-alpha RGBA8 artwork. Share the instance to reuse its bitmap.
 * @property width Positive image width in texels.
 * @property height Positive image height in texels.
 * @param rgba Tightly packed rows, four bytes per texel in RGBA order. Construction copies the array.
 */
class SceneImage(val width: Int, val height: Int, rgba: ByteArray) {
    init { require(width > 0 && height > 0 && width.toLong() * height * 4L == rgba.size.toLong()) }
    private val bytes = rgba.copyOf()
    /** Returns a new array of straight-alpha RGBA8 bytes. Mutating it leaves the image unchanged. */
    fun copyRgba(): ByteArray = bytes.copyOf()

    private var coverage: ByteArray? = null

    internal constructor(width: Int, height: Int, rgba: ByteArray, hits: ByteArray) : this(width, height, rgba) {
        coverage = hits
    }

    internal fun hit(x: Double, y: Double, size: Double): Boolean {
        val step = size / max(width, height)
        val col = floor(x / step + width * .5).toInt()
        val row = floor(y / step + height * .5).toInt()
        if (col !in 0 until width || row !in 0 until height) return false
        val index = row * width + col
        return (coverage?.get(index) ?: bytes[index*4+3]) != 0.toByte()
    }
}

/** A projected drawable in the back-to-front sequence of a [SceneFrame]. */
sealed interface SceneItem {
    /** Identity returned by picking, including generated group IDs. */
    val id: String
    /** Effective opacity after combining layer, object and animation contributions. */
    val opacity: Double
}

/**
 * A nonpickable image in screen pixels. Draw at [center] with the given unrotated dimensions,
 * then rotate clockwise by [rotation] degrees about that center.
 * @property id Stable identifier within the scene.
 * @property opacity Opacity multiplier from zero to one.
 * @property image Immutable source pixels.
 * @property center Center in physical viewport pixels.
 * @property widthPx Unrotated width in pixels.
 * @property heightPx Unrotated height in pixels.
 * @property rotation Clockwise degrees about the center.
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

/**
 * Screen-space marker or group badge used for both drawing and image-mask picking.
 * @property id Drawable ID. Generated clusters have an ID distinct from their object IDs.
 * @property center Absolute center in viewport pixels.
 * @property image Current bitmap.
 * @property sizePx Longest displayed image side in physical pixels, before rotation.
 * @property rotation Clockwise image rotation in degrees.
 * @property opacity Effective opacity from zero to one.
 * @property detail Artwork level chosen for this frame.
 * @property members Source object IDs. For a singleton this contains its own ID.
 * @property previousImage Optional outgoing bitmap retained during a crossfade.
 * @property imageMix Contribution of [image] from zero to one. The outgoing bitmap receives the complement.
 */
data class MarkerItem(
    override val id: String, val center: ScenePoint, val image: SceneImage, val sizePx: Double,
    val rotation: Double, override val opacity: Double, val detail: ClusterLod, val members: List<String>,
    val previousImage: SceneImage? = null, val imageMix: Double = 1.0,
    /** Leaf layer that owns this marker or cluster, for scoped content customization. */
    val layerId: String = "",
) : SceneItem

/**
 * Screen-space stroke, with an even-odd fill when closed.
 * @property id Source object ID returned by picking.
 * @property points Projected vertices in absolute viewport pixels, in drawing order.
 * @property colorArgb Packed ARGB stroke and fill color.
 * @property widthPx Full stroke width in physical pixels.
 * @property closed Connects the last vertex to the first and enables the fill.
 * @property opacity Effective opacity multiplier applied to the color.
 */
data class PathItem(
    override val id: String, val points: List<ScenePoint>, val colorArgb: Int, val widthPx: Double,
    val closed: Boolean, override val opacity: Double,
) : SceneItem

/**
 * Drawing and picking use the same projected snapshot, including animated geometry.
 * @property viewport Projection and pixel bounds used to produce this frame.
 * @property items Drawable sequence from back to front.
 */
class SceneFrame internal constructor(
    val viewport: SceneViewport,
    val items: List<SceneItem>,
    internal val isolation: List<IsolationBoundary> = emptyList(),
) {
    /** Visible isolation intervals in preorder after clustering and projection. */
    val groups: List<OverlayGroup> = if (isolation.isEmpty()) emptyList() else buildList {
        val ends = isolation.filter { it.compositeOpacity == null }.associate { it.id to it.index }
        for (event in isolation) {
            val opacity = event.compositeOpacity ?: continue
            add(OverlayGroup(event.index, ends.getValue(event.id),
                (event.style ?: LayerComposition()).copy(opacity = opacity)))
        }
    }

    /**
     * Returns the topmost visible item ID at [pixel] in absolute viewport pixels, or null outside
     * the viewport or on empty space. Marker hits follow the rotated image alpha mask, including
     * both contributing images during a crossfade. Paths use their stroke and closed fill.
     */
    fun pick(pixel: ScenePoint): String? {
        if (pixel.x < 0 || pixel.x >= viewport.width || pixel.y < 0 || pixel.y >= viewport.height) return null
        for (i in items.indices.reversed()) {
            val item = items[i]
            if (groups.any { group ->
                i in group.first until group.end && group.composition.mask?.alphaAt(pixel.x.toInt(), pixel.y.toInt()) == 0
            }) continue
            if (item.opacity <= 0.0) continue
            val hit = when (item) {
                is ImageItem -> false
                is MarkerItem -> item.hit(pixel)
                is PathItem -> item.hit(pixel)
            }
            if (hit) return item.id
        }
        return null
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
