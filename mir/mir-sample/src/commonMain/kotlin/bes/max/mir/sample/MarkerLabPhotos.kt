/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun LabPhotos(gallery: LabGallery<ImageBitmap>, anchor: Offset, live: LabLive, modifier: Modifier) {
    LaunchedEffect(gallery, gallery.expanded) {
        val start = withFrameNanos { it }
        var previous = 0L
        while (previous < FanMs) {
            val elapsed = withFrameNanos { (it - start) / 1_000_000 }
            gallery.advance(elapsed - previous)
            previous = elapsed
        }
    }
    Canvas(modifier) {
        val side = gallery.side.toFloat()
        val radius = when (val clip = gallery.clip) {
            PhotoClip.Circle -> side / 2
            PhotoClip.Square -> 0f
            is PhotoClip.Rounded -> clip.radiusPx.toFloat()
        }
        val outline = Path().apply {
            addRoundRect(RoundRect(0f, 0f, side, side, CornerRadius(radius)))
        }
        gallery.frame(anchor.x.toDouble(), anchor.y.toDouble()).forEach { pose ->
            val center = Offset(pose.x.toFloat(), pose.y.toFloat())
            val thumbnail = gallery.image(pose.slot) { key ->
                live.raster(live::now) { landscape(key) }
            }
            val selected = pose.slot.photo.id == gallery.selected
            rotate(pose.degrees.toFloat(), center) {
                translate(center.x - side / 2, center.y - side / 2) {
                    drawPath(outline, Ink.copy(alpha = .22f), style = Stroke(3.dp.toPx()))
                    clipPath(outline) {
                        drawImage(thumbnail)
                        val border = if (selected) Color(0xffffcc39) else Color.White
                        drawPath(outline, border, style = Stroke(6.dp.toPx()))
                    }
                }
            }
            live.drawn(pose.slot.photo.thumbnail, live.now())
        }
    }
}

private fun landscape(key: ThumbnailKey): ImageBitmap {
    val bitmap = ImageBitmap(key.resolution, key.resolution)
    val side = key.resolution.toFloat()
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(side, side)) {
        val sky = when (key.key) {
            "Dunes" -> Color(0xffef536e)
            "Lake" -> Color(0xff12aabb)
            else -> Color(0xff5555ba)
        }
        val phase = (key.revision % 4).toInt()
        val light = when (phase) {
            0 -> sky
            1 -> Color(0xffed6078)
            2 -> Color(0xff242159)
            else -> Color(0xff49ccdc)
        }
        val horizon = if (phase == 2) Color(0xff7648ae) else Color(0xffffda8a)
        drawRect(Brush.verticalGradient(listOf(light, horizon)))
        val sun = Offset((.68f - .14f * phase) * side, .32f * side)
        drawCircle(Color(0xffffefac), .15f * side, sun)
        when (key.key) {
            "Dunes" -> {
                drawCircle(Color(0xffffa337), .76f * side, Offset(.13f * side, 1.18f * side))
                drawCircle(Color(0xffce472f), .8f * side, Offset(side, 1.38f * side))
            }
            "Lake" -> {
                mountain(.23f, .34f, Lagoon)
                mountain(.92f, .42f, Ink)
                drawRect(Color(0xff36d8d0), Offset(0f, side * .65f))
                repeat(3) { i ->
                    val y = side * (.72f + i * .06f)
                    drawLine(Color.White, Offset(.46f * side, y), Offset(.75f * side, y), .018f * side)
                }
            }
            else -> {
                mountain(.4f, .21f, Color.White)
                mountain(.4f, .39f, Color(0xff784fac))
                mountain(.91f, .53f, Ink)
            }
        }
    }
    return bitmap
}

private fun DrawScope.mountain(x: Float, y: Float, color: Color) {
    val side = size.width
    drawPath(Path().apply {
        moveTo((x - .68f) * side, side)
        lineTo(x * side, y * side)
        lineTo((x + .68f) * side, side)
        close()
    }, color)
}
