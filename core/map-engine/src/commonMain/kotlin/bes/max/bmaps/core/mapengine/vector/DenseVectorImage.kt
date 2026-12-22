/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.VectorDetail
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import bes.max.mir.decodeVectorPaths
import bes.max.mir.decodeVectorFeatures
import bes.max.mir.VectorFeatures
import bes.max.mir.evaluate
import bes.max.mir.namesForChild

private const val SIDE = 512
internal const val DENSE_TILE_BYTES = 2 * 1024 * 1024
internal val denseVectorLayers = listOf("place", "transportation_name") + OfflineVectorStyle.paints.map { it.layer }.distinct()

internal val inspectionLayers = denseVectorLayers + listOf("poi", "poi_label", "mountain_peak", "aerodrome_label")

internal class DenseImage(
    val image: MirPixels,
    val names: List<bes.max.mir.VectorName>,
    val inspection: VectorInspection? = null,
)

internal fun denseVectorImage(
    bytes: ByteArray,
    detail: VectorDetail = VectorDetail(),
    style: DenseStyle = denseStyle(14 + detail.factor.countTrailingZeroBits()),
    native: Boolean = true,
    indexed: Boolean = false,
    inspect: Boolean = false,
    retained: VectorFeatures? = null,
    overviewStep: Int = 1,
    checkActive: () -> Unit = {},
): DenseImage? {
    if (overviewStep !in 1..64 || overviewStep.countOneBits() != 1) return null
    val overview = overviewStep > 1
    val source = retained ?: if (inspect && !overview) decodeVectorFeatures(bytes, inspectionLayers, style.lineNames) else null
    val contours = source?.paths ?: decodeVectorPaths(bytes, denseVectorLayers, lineNames = !overview && style.lineNames) ?: return null
    checkActive()
    if (native && overview) {
        val reduced = contours.renderOverview(style.palette, overviewStep, detail.factor, detail.x, detail.y)
        checkActive()
        if (reduced != null) {
            val edge = SIDE / overviewStep
            return DenseImage(MirPixels(edge, edge, reduced), emptyList())
        }
    }
    val pixels = if (native && !overview) {
        contours.renderRgba(style.palette, detail.factor, detail.x, detail.y)
    } else null
    checkActive()
    val rgba = pixels ?: canvasPixels(contours, detail, style, checkActive)
    if (overview) return DenseImage(MirPixels(SIDE, SIDE, rgba), emptyList())
    val geometry = if (indexed) contours.indexed(style.palette, detail.factor, detail.x, detail.y) else null
    checkActive()
    val names = contours.namesForChild(detail.factor, detail.x, detail.y,
        if (source == null) denseVectorLayers else inspectionLayers)
    val inspection = source?.let { VectorInspection(it, it.evaluate(style.palette), detail) }
    return DenseImage(
        MirPixels(SIDE, SIDE, rgba, preview(rgba), quadrantAtlas = false, indexed = geometry),
        names, inspection,
    )
}

private fun canvasPixels(
    contours: bes.max.mir.VectorPaths,
    detail: VectorDetail,
    style: DenseStyle,
    checkActive: () -> Unit,
): ByteArray {
    fun x(index: Int) = (contours.x(index) * detail.factor - detail.x) * SIDE
    fun y(index: Int) = (contours.y(index) * detail.factor - detail.y) * SIDE
    val paths = arrayOfNulls<Path>(denseVectorLayers.size)
    val strokes = arrayOfNulls<Path>(denseVectorLayers.size)
    contours.forEachPath { layer, polygon, start, count ->
        if (layer !in paths.indices) return@forEachPath
        val bucket = if (polygon) paths else strokes
        val path = bucket[layer] ?: Path().also { bucket[layer] = it }
        path.moveTo(x(start), y(start))
        for (index in start + 1 until start + count) {
            path.lineTo(x(index), y(index))
        }
        if (polygon) path.close()
    }
    checkActive()
    val bitmap = ImageBitmap(SIDE, SIDE)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply {
        color = Color(style.background)
        strokeCap = StrokeCap.Round
        strokeJoin = StrokeJoin.Round
    }
    canvas.drawRect(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), paint)
    for (rule in style.paints) {
        val bucket = if (rule.width == null) paths else strokes
        val path = bucket[denseVectorLayers.indexOf(rule.layer)] ?: continue
        paint.color = Color(rule.argb)
        paint.style = if (rule.width == null) PaintingStyle.Fill else PaintingStyle.Stroke
        paint.strokeWidth = (rule.width?.toFloat() ?: 0f)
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
