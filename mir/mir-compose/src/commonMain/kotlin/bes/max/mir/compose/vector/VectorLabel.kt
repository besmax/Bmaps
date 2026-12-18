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
