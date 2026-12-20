/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.vector

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp

internal class VectorLabel(
    val width: Int,
    val height: Int,
    val baseline: Float,
    val rtl: Boolean,
    val rgba: ByteArray,
)

internal fun shapeLabel(
    measurer: TextMeasurer,
    text: String,
    pixels: Float,
    maxEdge: Int,
): VectorLabel? {
    if (maxEdge !in 1..2048 || pixels !in 1f..maxEdge.toFloat()) return null
    if (text.length > 512 || text.isBlank() || text.any { it == '\n' || it == '\r' }) return null
    val density = Density(1f)
    val layout = measurer.measure(
        text = text,
        style = TextStyle(color = Color.White, fontSize = pixels.sp, textDirection = TextDirection.Content),
        density = density,
        softWrap = false,
        maxLines = 1,
    )
    val (width, height) = layout.size
    if (layout.hasVisualOverflow || width !in 1..maxEdge || height !in 1..maxEdge) return null
    val image = ImageBitmap(width, height)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat())) {
        drawText(layout)
    }
    val colors = IntArray(width * height)
    image.readPixels(colors)
    val rgba = ByteArray(colors.size * 4)
    colors.forEachIndexed { index, color ->
        val alpha = (color ushr 24).toByte()
        rgba.fill(alpha, index * 4, index * 4 + 4)
    }
    return VectorLabel(width, height, layout.firstBaseline, layout.getParagraphDirection(0) == ResolvedTextDirection.Rtl, rgba)
}

/** Shape a single place name with a dark foreground and white halo.
 * The returned premultiplied RGBA image can be shared across frames.
 * Invalid or overflowing runs return null. Call on the text measurer's owner thread.
 */
fun vectorNameTexture(
    measurer: TextMeasurer,
    text: String,
    pixels: Float,
): bes.max.mir.graphics.TextureImage? {
    if (pixels !in 1f..64f) return null
    val mask = shapeLabel(measurer, text, pixels, 504) ?: return null
    val radius = (pixels / 14f).toInt().coerceIn(1, 4)
    val width = mask.width + radius * 2
    val height = mask.height + radius * 2
    val rgba = ByteArray(width * height * 4)
    // Separable dilation on the shaped alpha mask keeps adjacent glyphs together.
    val row = ByteArray(width * height)
    for (y in 0 until mask.height) for (x in 0 until width) {
        var alpha = 0
        for (u in maxOf(0, x - radius * 2)..minOf(x, mask.width - 1)) {
            alpha = maxOf(alpha, mask.rgba[(y * mask.width + u) * 4 + 3].toInt() and 255)
        }
        row[(y + radius) * width + x] = alpha.toByte()
    }
    for (y in 0 until height) for (x in 0 until width) {
        var halo = 0
        for (v in maxOf(0, y - radius)..minOf(height - 1, y + radius)) {
            halo = maxOf(halo, row[v * width + x].toInt() and 255)
        }
        val ink = if (x in radius until width - radius && y in radius until height - radius) {
            mask.rgba[((y - radius) * mask.width + x - radius) * 4 + 3].toInt() and 255
        } else 0
        val i = (y * width + x) * 4
        val white = halo * (255 - ink) / 255
        rgba[i] = (white + ink * 31 / 255).toByte()
        rgba[i+1] = (white + ink * 46 / 255).toByte()
        rgba[i+2] = (white + ink * 59 / 255).toByte()
        rgba[i+3] = (white + ink).toByte()
    }
    return bes.max.mir.graphics.TextureImage(width, height, rgba)
}
