/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal expect fun nativePaths(bytes: ByteArray, names: ByteArray, output: FloatArray, labels: ByteArray): Int

/** Tile-local contours in requested layer order, with normalized buffered coordinates. */
class VectorPaths internal constructor(
    private val values: FloatArray,
    private val length: Int,
    /** Up to 64 tile-owned point names from the requested layers. */
    val names: List<VectorName>,
) {
    /** Visit each contour with layer index, polygon flag, first point index and point count. */
    fun forEachPath(visit: (Int, Boolean, Int, Int) -> Unit) {
        var offset = 0
        while (offset < length) {
            val count = values[offset + 1].toInt()
            val layer = values[offset].toInt()
            visit(kotlin.math.abs(layer) - 1, layer < 0, offset / 2 + 1, count)
            offset += 2 + count * 2
        }
    }

    /** Normalized horizontal coordinate at the first point index plus the local point index. */
    fun x(index: Int): Float = values[index * 2]

    /** Normalized vertical coordinate at the first point index plus the local point index. */
    fun y(index: Int): Float = values[index * 2 + 1]
}

/** Decode up to 2 MiB raw or gzip MVT on a worker. Returns null for invalid or oversized tiles.
 * Specify 1..64 distinct layer names. Close polygon rings and preserve nonzero winding during fill.
 */
fun decodeVectorPaths(bytes: ByteArray, layers: List<String>): VectorPaths? {
    if (bytes.size > 2097152 || layers.size !in 1..64) return null
    val keys = StringBuilder()
    for (name in layers) {
        if (name.length >= 16384 - keys.length || name.isEmpty() || '\u0000' in name) return null
        keys.append(name).append('\u0000')
    }
    if (layers.distinct().size != layers.size) return null
    val encoded = keys.toString().encodeToByteArray()
    if (encoded.size > 16384) return null
    val labels = ByteArray(16897)
    val gzip = bytes.size >= 2 && bytes[0] == 31.toByte() && bytes[1] == (-117).toByte()
    val output = FloatArray(if (gzip) 1048576 else (bytes.size * 2).coerceIn(1024, 1048576))
    val used = nativePaths(bytes, encoded, output, labels)
    if (used !in 0..output.size) return null
    // Compact the three-field native header into one point slot.
    var read = 0
    var write = 0
    while (read < used) {
        val layer = output[read] + 1f
        val count = output[read + 2].toInt()
        output[write++] = if (output[read + 1] == 3f) -layer else layer
        output[write++] = count.toFloat()
        read += 3
        output.copyInto(output, write, read, read + count * 2)
        read += count * 2
        write += count * 2
    }
    return VectorPaths(output, write, labels.unpackNames())
}
