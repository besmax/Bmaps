/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.graphics

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace

// The native upload budget is eight MiB per frame.
private const val MaxTilePixels = 8 * 1024 * 1024 / 4

internal actual fun decodeMirPixels(bytes: ByteArray): MirPixels? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val width = options.outWidth
    val height = options.outHeight
    if (options.outMimeType !in listOf("image/png", "image/jpeg") || width <= 0 || height <= 0 ||
        width.toLong() * height > MaxTilePixels) return null

    options.inJustDecodeBounds = false
    options.inScaled = false
    options.inPremultiplied = false
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    return try {
        if (bitmap.width != width || bitmap.height != height) return null
        val argb = IntArray(width * height)
        bitmap.getPixels(argb, 0, width, 0, 0, width, height)
        MirPixels(width, height, packMirPremultipliedPixels(argb))
    } finally {
        bitmap.recycle()
    }
}

internal fun packMirPremultipliedPixels(argb: IntArray): ByteArray {
    val rgba = ByteArray(argb.size * 4)
    for (index in argb.indices) {
        val pixel = argb[index]
        val alpha = pixel ushr 24
        val offset = index * 4
        rgba[offset] = premultiply(pixel ushr 16 and 255, alpha)
        rgba[offset + 1] = premultiply(pixel ushr 8 and 255, alpha)
        rgba[offset + 2] = premultiply(pixel and 255, alpha)
        rgba[offset + 3] = alpha.toByte()
    }
    return rgba
}

private fun premultiply(component: Int, alpha: Int) = ((component * alpha + 127) / 255).toByte()
