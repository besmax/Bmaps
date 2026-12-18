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
internal val denseVectorLayers = listOf("place", "transportation_name") + OfflineVectorStyle.paints.map { it.layer }.distinct()

internal fun denseVectorImage(
    bytes: ByteArray,
    detail: VectorDetail = VectorDetail(),
    native: Boolean = true,
    checkActive: () -> Unit = {},
): RasterTileBytes.Dense? {
    val contours = decodeVectorPaths(bytes, denseVectorLayers, lineNames = true) ?: return null
    checkActive()
    val pixels = if (native) {
        val widthScale = kotlin.math.sqrt(detail.factor.toDouble())
        val paints = OfflineVectorStyle.paints.map { it.copy(width = it.width?.times(widthScale)) }
        contours.renderRgba(paints, 0xfff5f3ea.toInt(), detail.factor, detail.x, detail.y)
    } else null
    checkActive()
    val rgba = pixels ?: canvasPixels(contours, detail, checkActive)
    val names = contours.names.mapNotNull { name ->
        val x = name.x * detail.factor - detail.x
        val y = name.y * detail.factor - detail.y
        if (x >= 0 && x < 1 && y >= 0 && y < 1) name.copy(x = x, y = y, dx = name.dx * detail.factor, dy = name.dy * detail.factor) else null
    }
    return RasterTileBytes.Dense(MirPixels(SIDE, SIDE, rgba, preview(rgba)), names)
}

private fun canvasPixels(
    contours: bes.max.mir.VectorPaths,
    detail: VectorDetail,
    checkActive: () -> Unit,
): ByteArray {
    fun x(index: Int) = (contours.x(index) * detail.factor - detail.x) * SIDE
    fun y(index: Int) = (contours.y(index) * detail.factor - detail.y) * SIDE
    val paths = arrayOfNulls<Path>(denseVectorLayers.size)
    val fill = denseVectorLayers.map { layer -> OfflineVectorStyle.paints.any { it.layer == layer && it.width == null } }
    contours.forEachPath { layer, polygon, start, count ->
        if (polygon == fill[layer]) {
            val path = paths[layer] ?: Path().also { paths[layer] = it }
            path.moveTo(x(start), y(start))
            for (index in start + 1 until start + count) {
                path.lineTo(x(index), y(index))
            }
            if (polygon) path.close()
        }
    }
    checkActive()
    val bitmap = ImageBitmap(SIDE, SIDE)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply {
        color = Color(0xfff5f3ea)
        strokeCap = StrokeCap.Round
        strokeJoin = StrokeJoin.Round
    }
    canvas.drawRect(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), paint)
    for (rule in OfflineVectorStyle.paints) {
        val path = paths[denseVectorLayers.indexOf(rule.layer)] ?: continue
        paint.color = Color(rule.argb)
        paint.style = if (rule.width == null) PaintingStyle.Fill else PaintingStyle.Stroke
        paint.strokeWidth = (rule.width?.toFloat() ?: 0f) * kotlin.math.sqrt(detail.factor.toFloat())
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
    return pixels
}

private fun preview(colors: ByteArray): MirPixels {
    val edge = SIDE / 2
    val rgba = ByteArray(edge * edge * 4)
    for (row in 0 until edge) for (column in 0 until edge) {
        val src = (row * 2 * SIDE + column * 2) * 4
        val dst = (row * edge + column) * 4
        for (c in 0..2) {
            val i = src + c
            val sum = (colors[i].toInt() and 255) + (colors[i+4].toInt() and 255) +
                (colors[i+SIDE*4].toInt() and 255) + (colors[i+SIDE*4+4].toInt() and 255)
            rgba[dst + c] = ((sum + 2) / 4).toByte()
        }
        rgba[dst + 3] = -1
    }
    return MirPixels(edge, edge, rgba)
}
