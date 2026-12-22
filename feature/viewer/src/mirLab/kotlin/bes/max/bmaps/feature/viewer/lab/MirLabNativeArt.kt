/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.vector.toPath
import bes.max.bmaps.core.mapengine.overlay.MapMarkerArtwork
import bes.max.bmaps.core.mapengine.overlay.MapMarkerIcon
import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.MapMarkerPose
import bes.max.bmaps.core.mapengine.overlay.MapPhotoLayout
import bes.max.bmaps.core.mapengine.overlay.MapPhotoShape
import bes.max.bmaps.feature.viewer.annotations.ui.icons.MarkerIcons
import bmaps.feature.viewer.generated.resources.Res
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class MirLabMotionPreset {
    GROW, SHRINK, FADE, SPRING, PULSE, MOVE, ROTATE, MORPH, CROSSFADE, ORBIT,
}

private const val CONTENT_STEPS = 12
private val accent = Color(0xff087c76)

/** One owner per lab scene. Keep only the prepared textures after the local photos are decoded. */
internal class MirLabNativeArt(
    photos: List<MapMarkerImage?>,
    place: MapMarkerImage? = null,
) {
    val loadedPhotos = photos.take(4).count { it != null }
    val hasSvg = place != null
    private val icons = MapMarkerIcon.entries.associateWith { kind ->
        if (kind == MapMarkerIcon.PIN && place != null) place else MapMarkerImage.icon(kind, accent)
    }
    private val thumbnails = MapPhotoShape.entries.mapIndexed { i, shape ->
        MapMarkerImage.photo(photos.getOrNull(i), shape)
    }
    private val groups = MapPhotoLayout.entries.associateWith { layout ->
        MapMarkerImage.group(List(4) { photos.getOrNull(it) }, layout)
    }
    private val morph = List(CONTENT_STEPS + 1) { step ->
        MapMarkerImage.photo(photos.firstOrNull(), MapPhotoShape.ROUNDED, cornerFraction = .5f * step / CONTENT_STEPS)
    }
    private val crossfade = List(CONTENT_STEPS + 1) { step ->
        icons.getValue(MapMarkerIcon.CAMERA).blend(icons.getValue(MapMarkerIcon.STAR), step.toFloat() / CONTENT_STEPS)
    }

    fun icon(kind: MapMarkerIcon, sizePx: Float = 48f) = MapMarkerArtwork(icons.getValue(kind), sizePx)

    fun photo(index: Int, layout: MapPhotoLayout? = null, sizePx: Float = 80f): MapMarkerArtwork {
        val image = if (layout == null) thumbnails[index.mod(thumbnails.size)] else groups.getValue(layout)
        return MapMarkerArtwork(image, sizePx)
    }

    /** Caller owns time. A paused or reduced-motion scene needs no frame callbacks from the artwork. */
    fun animate(
        preset: MirLabMotionPreset,
        progress: Float,
        sizePx: Float = 48f,
        reducedMotion: Boolean = false,
        from: MapMarkerArtwork? = null,
    ): MapMarkerArtwork {
        require(progress.isFinite())
        val t = if (reducedMotion) 1f else progress.coerceIn(0f, 1f)
        if (t == 0f && from != null) return from
        val smooth = t * t * (3 - 2 * t)
        val frames = when (preset) {
            MirLabMotionPreset.MORPH -> morph
            MirLabMotionPreset.CROSSFADE -> crossfade
            else -> null
        }
        val image = if (frames != null) {
            val first = from?.let { frames.indexOf(it.image).coerceAtLeast(0) } ?: 0
            frames[(first + (CONTENT_STEPS - first) * smooth).roundToInt()]
        } else {
            from?.image ?: icons.getValue(MapMarkerIcon.PIN)
        }
        val pose = samplePose(preset, t, smooth, sizePx, from?.pose)
        return MapMarkerArtwork(image, interpolate(from?.sizePx ?: sizePx, sizePx, smooth), pose)
    }

    companion object {
        @OptIn(ExperimentalResourceApi::class)
        suspend fun load(): MirLabNativeArt = withContext(Dispatchers.Default) {
            val photos = List(4) { index ->
                ensureActive()
                try {
                    MapMarkerImage.decode(Res.readBytes("files/lab/photo$index.jpg"))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
            ensureActive()
            val place = try {
                placeIcon()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            ensureActive()
            MirLabNativeArt(photos, place)
        }
    }
}

private fun interpolate(a: Float, b: Float, t: Float) = if (t == 1f) b else a + (b - a) * t

private fun samplePose(
    preset: MirLabMotionPreset, t: Float, smooth: Float, size: Float, from: MapMarkerPose?,
): MapMarkerPose {
    val base = from ?: when (preset) {
        MirLabMotionPreset.GROW, MirLabMotionPreset.SPRING -> MapMarkerPose(scale = 0f)
        MirLabMotionPreset.FADE -> MapMarkerPose(opacity = 0f)
        else -> MapMarkerPose()
    }
    val spring = if (preset == MirLabMotionPreset.SPRING && t < 1f) {
        (1 - exp(-6.0 * t) * cos(10.0 * t)).toFloat()
    } else smooth
    val pulse = if (preset == MirLabMotionPreset.PULSE) .24f * sin(PI * t).toFloat() else 0f
    val orbit = preset == MirLabMotionPreset.ORBIT && t < 1f
    val angle = 2 * PI * t
    val dx = if (orbit) size * .5f * sin(angle).toFloat() else 0f
    val dy = if (orbit) size * .5f * (cos(angle).toFloat() - 1f) else 0f
    return MapMarkerPose(
        scale = interpolate(base.scale, if (preset == MirLabMotionPreset.SHRINK) 0f else 1f, spring) + pulse,
        opacity = interpolate(base.opacity, 1f, smooth),
        rotationDegrees = interpolate(base.rotationDegrees, if (preset == MirLabMotionPreset.ROTATE) 360f else 0f, smooth),
        offsetX = interpolate(base.offsetX, if (preset == MirLabMotionPreset.MOVE) size else 0f, smooth) + dx,
        offsetY = interpolate(base.offsetY, 0f, smooth) + dy,
    )
}

private suspend fun placeIcon(): MapMarkerImage? {
    val asset = MarkerIcons.asset("place")
    val side = 128
    val bitmap = ImageBitmap(side, side)
    val canvas = Canvas(bitmap)
    val scale = side / maxOf(asset.vector.viewportWidth, asset.vector.viewportHeight)
    canvas.scale(scale, scale)
    val paint = Paint().apply { color = accent }
    asset.paths.forEach { canvas.drawPath(it.toPath(), paint) }
    val argb = IntArray(side * side)
    bitmap.readPixels(argb)
    return MapMarkerImage.rgba(side, side, markerRgba(argb))
}

internal fun markerRgba(argb: IntArray): ByteArray {
    val rgba = ByteArray(argb.size * 4)
    for (i in argb.indices) {
        val color = argb[i]
        val alpha = color ushr 24
        for (c in 0..2) {
            val channel = color ushr (16 - 8 * c) and 255
            rgba[4 * i + c] = ((channel * alpha + 127) / 255).toByte()
        }
        rgba[4 * i + 3] = alpha.toByte()
    }
    return rgba
}
