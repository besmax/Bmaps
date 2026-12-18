/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

/** Share this key across instances. Advance revision for every visual change, including theme or density. */
data class MarkerArtworkKey(val id: Long, val revision: Long, val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0)
    }

    internal val pixelCount get() = width.toLong() * height
}

class MarkerArtworkPixels internal constructor(val key: MarkerArtworkKey, private val rgba: ByteArray) {
    /** Tightly packed, top-down premultiplied sRGB RGBA8. The caller owns the returned bytes. */
    fun copyRgba(): ByteArray = rgba.copyOf()
}

/**
 * Confine to the Compose UI thread. The byte limit covers resident pixels. A miss also needs
 * temporary bitmap and readback storage. Enqueue the upload synchronously without reentering.
 */
class MarkerArtworkRecorder(
    private val byteBudget: Long,
    private val maxEntries: Int = 256,
    private val upload: (MarkerArtworkPixels) -> Unit,
) {
    init {
        require(byteBudget >= 0 && maxEntries > 0)
    }

    private val entries = linkedMapOf<MarkerArtworkKey, MarkerArtworkPixels>()
    var bytes = 0L
        private set

    /** Check before requesting artwork so the host can supply a placeholder when needed. */
    fun accepts(key: MarkerArtworkKey): Boolean =
        key.width <= MaxArtworkSide && key.height <= MaxArtworkSide &&
            key.pixelCount <= minOf(byteBudget, Int.MAX_VALUE.toLong()) / 4

    internal operator fun contains(key: MarkerArtworkKey) = key in entries

    /** Touch a resident entry or retrieve its pixels for renderer recovery. */
    operator fun get(key: MarkerArtworkKey): MarkerArtworkPixels? {
        val pixels = entries.remove(key) ?: return null
        entries[key] = pixels
        return pixels
    }

    internal fun record(key: MarkerArtworkKey, readPixels: (IntArray) -> Unit): MarkerArtworkPixels? {
        this[key]?.let { return it }
        if (!accepts(key)) return null

        val argb = IntArray(key.pixelCount.toInt())
        readPixels(argb)
        val pixels = MarkerArtworkPixels(key, argb.toPremultipliedRgba())
        upload(pixels)

        val charge = key.pixelCount * 4
        while (entries.size >= maxEntries || bytes > byteBudget - charge) {
            val oldest = entries.keys.iterator()
            bytes -= oldest.next().pixelCount * 4
            oldest.remove()
        }
        entries[key] = pixels
        bytes += charge
        return pixels
    }
}

private fun IntArray.toPremultipliedRgba(): ByteArray {
    val rgba = ByteArray(size * 4)
    var offset = 0
    for (pixel in this) {
        val alpha = pixel ushr 24
        rgba[offset++] = premultiply(pixel ushr 16, alpha)
        rgba[offset++] = premultiply(pixel ushr 8, alpha)
        rgba[offset++] = premultiply(pixel, alpha)
        rgba[offset++] = alpha.toByte()
    }
    return rgba
}

private fun premultiply(channel: Int, alpha: Int) = (((channel and 255) * alpha + 127) / 255).toByte()

// Keep fixed constraints representable and cap the dimensions of software bitmaps.
private const val MaxArtworkSide = 8190
