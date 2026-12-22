/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.graphics

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.use

internal actual fun decodeMirPixels(bytes: ByteArray): MirPixels? {
    if (bytes.isEmpty()) return null
    return try {
        Data.makeFromBytes(bytes).use { data ->
            Codec.makeFromData(data).use { codec -> codec.decodeRgba() }
        }
    } catch (_: Exception) {
        null
    }
}

private fun Codec.decodeRgba(): MirPixels? {
    val format = encodedImageFormat
    when (format) {
        EncodedImageFormat.PNG, EncodedImageFormat.JPEG -> Unit
        else -> return null
    }
    val width = this.width
    val height = this.height
    // The raster uploader accepts at most 8 MiB between frames, including a single upload.
    if (width <= 0 || height <= 0 || width.toLong() * height > 2L * 1024 * 1024) return null
    val alpha = if (format == EncodedImageFormat.JPEG) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL
    val info = ImageInfo(width, height, ColorType.RGBA_8888, alpha, ColorSpace.sRGB)
    return Bitmap().use { bitmap ->
        if (!bitmap.allocPixels(info)) return null
        readPixels(bitmap)
        val rgba = bitmap.readPixels(info, width * 4) ?: return null
        MirPixels(width, height, rgba)
    }
}
