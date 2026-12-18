/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import bes.max.mir.decodeVectorPaths

private const val SIDE = 512
internal const val DENSE_TILE_BYTES = 2 * 1024 * 1024
private val layers = listOf("place") + OfflineVectorStyle.paints.map { it.layer }.distinct()

internal fun denseVectorImage(bytes: ByteArray): RasterTileBytes.Dense? {
    val contours = decodeVectorPaths(bytes, layers) ?: return null
    val paths = arrayOfNulls<Path>(layers.size)
    val fill = layers.map { layer -> OfflineVectorStyle.paints.any { it.layer == layer && it.width == null } }
    contours.forEachPath { layer, polygon, start, count ->
        if (polygon == fill[layer]) {
            val path = paths[layer] ?: Path().also { paths[layer] = it }
            path.moveTo(contours.x(start) * SIDE, contours.y(start) * SIDE)
            for (index in start + 1 until start + count) {
                path.lineTo(contours.x(index) * SIDE, contours.y(index) * SIDE)
            }
            if (polygon) path.close()
        }
    }
    val bitmap = ImageBitmap(SIDE, SIDE)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply {
        color = Color(0xfff5f3ea)
        strokeCap = StrokeCap.Round
        strokeJoin = StrokeJoin.Round
    }
    canvas.drawRect(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), paint)
    for (rule in OfflineVectorStyle.paints) {
        val path = paths[layers.indexOf(rule.layer)] ?: continue
        paint.color = Color(rule.argb)
        paint.style = if (rule.width == null) PaintingStyle.Fill else PaintingStyle.Stroke
        paint.strokeWidth = rule.width?.toFloat() ?: 0f
        canvas.drawPath(path, paint)
    }
    val colors = IntArray(SIDE * SIDE)
    bitmap.readPixels(colors)
    val pixels = ByteArray(colors.size * 4)
    for (i in colors.indices) {
        val color = colors[i]
        pixels[i * 4] = (color ushr 16).toByte()
        pixels[i * 4 + 1] = (color ushr 8).toByte()
        pixels[i * 4 + 2] = color.toByte()
        pixels[i * 4 + 3] = -1
    }
    return RasterTileBytes.Dense(MirPixels(SIDE, SIDE, pixels), contours.names)
}
