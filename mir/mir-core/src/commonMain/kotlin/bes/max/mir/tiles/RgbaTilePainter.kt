/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.MirError
import bes.max.mir.MirResult
import bes.max.mir.graphics.TextureImage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.*

/** Decode tightly packed premultiplied RGBA8 rows and area-filter the full footprint on reduction. */
fun rgbaTilePainter(): TilePainter = RgbaPainter

private object RgbaPainter : TilePainter {
    override suspend fun paint(target: TileTarget, bytes: ByteArray): MirResult<TextureImage> = with(target) {
        if (sourceWidth !in 1..65535 || sourceHeight !in 1..65535 ||
            outputWidth !in 1..sourceWidth || outputHeight !in 1..sourceHeight ||
            size > Int.MAX_VALUE || bytes.size.toLong() != sourceWidth.toLong() * sourceHeight * 4
        ) return MirResult.Err(MirError.InvalidArgument)
        if (outputWidth == sourceWidth && outputHeight == sourceHeight) {
            return MirResult.Ok(TextureImage(outputWidth, outputHeight, bytes))
        }
        val result = ByteArray(size.toInt())
        val dx = sourceWidth.toDouble() / outputWidth
        val dy = sourceHeight.toDouble() / outputHeight
        for (y in 0 until outputHeight) {
            currentCoroutineContext().ensureActive()
            val top = y * dy
            val bottom = min(sourceHeight.toDouble(), (y + 1) * dy)
            for (x in 0 until outputWidth) {
                val left = x * dx
                val right = min(sourceWidth.toDouble(), (x + 1) * dx)
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                var alpha = 0.0
                for (row in top.toInt() until ceil(bottom).toInt()) {
                    val h = min(row + 1.0, bottom) - max(row.toDouble(), top)
                    for (column in left.toInt() until ceil(right).toInt()) {
                        val weight = (min(column + 1.0, right) - max(column.toDouble(), left)) * h
                        val i = (row * sourceWidth + column) * 4
                        red += (bytes[i].toInt() and 255) * weight
                        green += (bytes[i+1].toInt() and 255) * weight
                        blue += (bytes[i+2].toInt() and 255) * weight
                        alpha += (bytes[i+3].toInt() and 255) * weight
                    }
                }
                val offset = (y * outputWidth + x) * 4
                result[offset] = (red / (dx * dy)).roundToInt().toByte()
                result[offset+1] = (green / (dx * dy)).roundToInt().toByte()
                result[offset+2] = (blue / (dx * dy)).roundToInt().toByte()
                result[offset+3] = (alpha / (dx * dy)).roundToInt().toByte()
            }
        }
        MirResult.Ok(TextureImage(outputWidth, outputHeight, result))
    }
}
