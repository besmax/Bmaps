/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.overlay

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/** Offsets are physical screen pixels. Positive rotation is clockwise about the map anchor. */
data class MapMarkerPose(
    val scale: Float = 1f,
    val opacity: Float = 1f,
    val rotationDegrees: Float = 0f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
)

/** The longest side in physical pixels at unit scale. Reuse [image] across pose changes. */
data class MapMarkerArtwork(
    val image: MapMarkerImage,
    val sizePx: Float = 48f,
    val pose: MapMarkerPose = MapMarkerPose(),
)

internal val MapMarker.artworkOverscanPx: Int
    get() {
        val art = artwork ?: return 0
        val transform = art.transform(this, 0f, 0f) ?: return 0
        return ceil(maxOf(abs(transform.cx) + transform.rx, abs(transform.cy) + transform.ry)).toInt()
    }

internal fun MapMarker.artworkVisible(anchor: Offset, width: Int, height: Int): Boolean =
    artwork?.transform(this, anchor.x, anchor.y)?.visible(width.toDouble(), height.toDouble()) == true

internal fun MapMarker.artworkQuad(x: Float, y: Float, width: Double, height: Double): MirGraphicsQuad? {
    val art = artwork ?: return null
    val transform = art.transform(this, x, y) ?: return null
    if (!transform.visible(width, height)) return null
    return MirGraphicsQuad(art.image.pixels, transform.corners(), transform.opacity)
}

internal fun MapMarker.hitArtwork(anchor: Offset, pixel: Offset): Boolean =
    artworkTapDistanceSquared(anchor, pixel) == 0f

/** Exact hits win. A transparent pixel otherwise competes by distance to the posed center. */
internal fun MapMarker.artworkTapDistanceSquared(anchor: Offset, pixel: Offset): Float {
    val art = artwork ?: return Float.POSITIVE_INFINITY
    val transform = art.transform(this, anchor.x, anchor.y) ?: return Float.POSITIVE_INFINITY
    val dx = pixel.x - transform.cx
    val dy = pixel.y - transform.cy
    val u = .5f + (dx * transform.cosine + dy * transform.sine) / (2 * transform.halfWidth)
    val v = .5f + (dy * transform.cosine - dx * transform.sine) / (2 * transform.halfHeight)
    if (u >= 0f && u < 1f && v >= 0f && v < 1f &&
        art.image.hit((u * art.image.width).toInt(), (v * art.image.height).toInt())) return 0f
    return (dx * dx + dy * dy).coerceAtLeast(Float.MIN_VALUE)
}

private fun MapMarkerArtwork.transform(marker: MapMarker, x: Float, y: Float): ArtworkTransform? {
    val opacity = marker.color.alpha * pose.opacity
    val size = sizePx * pose.scale
    if (opacity !in (.5f / 255f)..1f || size !in .01f..65535f || sizePx <= 0f ||
        !pose.rotationDegrees.isFinite() || !image.visible) return null
    val radians = (pose.rotationDegrees % 360f) * (kotlin.math.PI / 180.0)
    val cosine = cos(radians).toFloat()
    val sine = sin(radians).toFloat()
    val unit = .5f * size / maxOf(image.width, image.height)
    val halfWidth = unit * image.width
    val halfHeight = unit * image.height
    val lift = if (marker.anchor == MapMarkerAnchor.BOTTOM_CENTER) halfHeight else 0f
    val cx = x + pose.offsetX + sine * lift
    val cy = y + pose.offsetY - cosine * lift
    if (!cx.isFinite() || !cy.isFinite()) return null
    return ArtworkTransform(cx, cy, halfWidth, halfHeight, cosine, sine, opacity)
}

private class ArtworkTransform(
    val cx: Float, val cy: Float, val halfWidth: Float, val halfHeight: Float,
    val cosine: Float, val sine: Float, val opacity: Float,
) {
    val rx = abs(cosine) * halfWidth + abs(sine) * halfHeight
    val ry = abs(sine) * halfWidth + abs(cosine) * halfHeight

    fun visible(width: Double, height: Double) =
        cx + rx > 0 && cy + ry > 0 && cx - rx < width && cy - ry < height

    fun corners(): FloatArray {
        val ux = cosine * halfWidth
        val uy = sine * halfWidth
        val vx = -sine * halfHeight
        val vy = cosine * halfHeight
        return floatArrayOf(
            cx - ux - vx, cy - uy - vy, cx + ux - vx, cy + uy - vy,
            cx + ux + vx, cy + uy + vy, cx - ux + vx, cy - uy + vy,
        )
    }
}
