/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.overlay

import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.decodeMirPixels
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

enum class MapMarkerIcon { PIN, CAMERA, STAR, ARROW, FLAG }
enum class MapPhotoShape { CIRCLE, SQUARE, ROUNDED, PIN }
enum class MapPhotoLayout { STACK, FAN, GRID }

private const val MAX_IMAGE_PIXELS = 2L * 1024 * 1024
private const val MAX_ENCODED_BYTES = 4 * 1024 * 1024

/**
 * Immutable premultiplied sRGB texture. Prepare once on a worker and share across marker IDs.
 * Replacing the instance changes the texture identity without modifying already submitted frames.
 */
class MapMarkerImage internal constructor(
    internal val pixels: MirPixels,
    private val coverage: ByteArray? = null,
) {
    val width: Int get() = pixels.width
    val height: Int get() = pixels.height
    internal val visible = (0 until width * height).any { alpha(it) != 0 }

    private fun alpha(index: Int) = (coverage?.get(index) ?: pixels.rgba[index * 4 + 3]).toInt() and 255

    internal fun hit(x: Int, y: Int) = x in 0 until width && y in 0 until height && alpha(y * width + x) > 0

    /** Prepare a bounded set of intermediate images off the render path for a content transition. */
    fun blend(other: MapMarkerImage, fraction: Float): MapMarkerImage {
        require(fraction in 0f..1f && width == other.width && height == other.height)
        if (fraction == 0f || other === this) return this
        if (fraction == 1f) return other
        fun mix(a: Int, b: Int) = (a + (b - a) * fraction).roundToInt().toByte()
        val rgba = ByteArray(pixels.rgba.size) { i ->
            mix(pixels.rgba[i].toInt() and 255, other.pixels.rgba[i].toInt() and 255)
        }
        val mask = if (coverage == null && other.coverage == null) null else {
            ByteArray(width * height) { mix(alpha(it), other.alpha(it)) }
        }
        return MapMarkerImage(MirPixels(width, height, rgba), mask)
    }

    companion object {
        /** Decode bounded local PNG or JPEG data using the platform raster decoder. */
        fun decode(bytes: ByteArray): MapMarkerImage? = decodeMarkerImage(bytes, ::decodeMirPixels)

        /** Copies tightly packed, premultiplied RGBA8. */
        fun rgba(width: Int, height: Int, rgba: ByteArray): MapMarkerImage? {
            if (!validLength(width, height, rgba.size)) return null
            return checkedImage(MirPixels(width, height, rgba.copyOf()))
        }

        fun icon(icon: MapMarkerIcon, color: Color): MapMarkerImage = renderMarkerIcon(icon, color)

        /** Null images use a local placeholder. Corner fraction is relative to the image side. */
        fun photo(
            image: MapMarkerImage?,
            shape: MapPhotoShape = MapPhotoShape.CIRCLE,
            borderPx: Float = 4f,
            shadow: Boolean = true,
            cornerFraction: Float = .22f,
            fit: Boolean = false,
        ): MapMarkerImage {
            require(borderPx in 0f..16f && cornerFraction in 0f..0.5f)
            return renderMarkerPhoto(image, shape, borderPx, shadow, cornerFraction, fit)
        }

        /** One reusable composite and one map hit target. Only the first four thumbnails are read. */
        fun group(
            images: List<MapMarkerImage?>,
            layout: MapPhotoLayout,
            count: Int = images.size,
        ): MapMarkerImage {
            require(count >= 0)
            return renderMarkerGroup(images.take(4), layout, count)
        }
    }
}

internal fun decodeMarkerImage(bytes: ByteArray, decode: (ByteArray) -> MirPixels?): MapMarkerImage? {
    if (bytes.size !in 1..MAX_ENCODED_BYTES) return null
    val pixels = try {
        decode(bytes)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    } ?: return null
    return checkedImage(pixels)
}

private fun validLength(width: Int, height: Int, bytes: Int): Boolean {
    val area = width.toLong() * height
    return width > 0 && height > 0 && area <= MAX_IMAGE_PIXELS && area * 4 == bytes.toLong()
}

private fun checkedImage(pixels: MirPixels): MapMarkerImage? {
    val rgba = pixels.rgba
    if (!validLength(pixels.width, pixels.height, rgba.size)) return null
    if (!pixels.opaque) {
        for (i in rgba.indices step 4) {
            val a = rgba[i + 3].toInt() and 255
            for (c in 0..2) if ((rgba[i + c].toInt() and 255) > a) return null
        }
    }
    return MapMarkerImage(pixels)
}

/** Copy the same premultiplied marker artwork for the live Compose fallback. */
expect fun MapMarkerImage.toMarkerBitmap(): androidx.compose.ui.graphics.ImageBitmap
