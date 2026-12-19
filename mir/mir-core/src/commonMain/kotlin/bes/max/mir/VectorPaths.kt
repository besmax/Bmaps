/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal expect fun nativeRender(paths: FloatArray, length: Int, rules: IntArray, scale: Int, x: Int, y: Int, step: Int, rgba: ByteArray): Boolean

internal expect fun nativePaths(bytes: ByteArray, names: ByteArray, output: FloatArray, labels: ByteArray): Int

/** Tile-local contours in requested layer order, with normalized buffered coordinates. */
class VectorPaths internal constructor(
    values: FloatArray,
    internal val length: Int,
    private val layers: List<String>,
    /** Up to 64 tile-owned names from the requested layers. */
    val names: List<VectorName>,
) {
    // Both native painters pin element zero even when a filtered tile only has a background.
    internal val values = if (values.isEmpty()) FloatArray(1) else values

    /** Apply [style] to already decoded contours using the same child and budget rules as the paint overload. */
    fun renderRgba(style: VectorStyle, scale: Int = 1, x: Int = 0, y: Int = 0): ByteArray? =
        renderRgba(style.paints, style.background, scale, x, y)

    /** Render a 512 × 512 opaque RGBA8 tile on a worker, with nonzero fills and round strokes.
     * Fills select polygon rings and widths select line strings.
     * [paints] selects up to 64 decoded layers in paint order. Use opaque colors and widths
     * from 0.001 to 64 output pixels. [background] is opaque ARGB. [scale] divides each axis
     * into 1..8 children. [x] and [y] select a zero-based child from the top left.
     * Returns null on invalid style, invalid child or exhausted work budget.
     */
    fun renderRgba(paints: List<VectorPaint>, background: Int, scale: Int = 1, x: Int = 0, y: Int = 0): ByteArray? {
        val rules = encodeRules(paints, background, scale, x, y) ?: return null
        return ByteArray(512 * 512 * 4).takeIf { nativeRender(values, length, rules, scale, x, y, 1, it) }
    }

    /**
     * Render the same opaque child as [renderRgba] and return a filtered RGBA8 square
     * of side 512 / [step]. The native worker averages complete blocks before transfer.
     * Returns null on paint failure or for steps other than powers of two from 2 to 64.
     */
    fun renderOverview(style: VectorStyle, step: Int, scale: Int = 1, x: Int = 0, y: Int = 0): ByteArray? {
        if (step !in 2..64 || step.countOneBits() != 1) return null
        val rules = encodeRules(style.paints, style.background, scale, x, y) ?: return null
        return ByteArray(512 * 512 * 4 / (step * step)).takeIf {
            nativeRender(values, length, rules, scale, x, y, step, it)
        }
    }

    /** Prepare an optional indexed representation on a worker for the same child as [renderRgba].
     * Pass the result unchanged to a matching texture. Null requests ordinary texture sampling.
     */
    fun indexed(style: VectorStyle, scale: Int = 1, x: Int = 0, y: Int = 0): ByteArray? {
        val rules = encodeRules(style.paints, style.background, scale, x, y) ?: return null
        val output = ByteArray(1024 * 1024)
        val used = nativeIndexed(values, length, rules, scale, x, y, output)
        return if (used in 1..output.size) output.copyOf(used) else null
    }

    private fun encodeRules(paints: List<VectorPaint>, background: Int, scale: Int, x: Int, y: Int): IntArray? {
        if (paints.size > 64 || background ushr 24 != 255 || scale !in 1..8 ||
            x !in 0 until scale || y !in 0 until scale) return null
        val rules = IntArray(3 + 3 * paints.size)
        rules[0] = background
        paints.forEachIndexed { index, paint ->
            val layer = layers.indexOf(paint.layer)
            if (layer < 0 || paint.argb ushr 24 != 255) return null
            val offset = 3 + index * 3
            rules[offset] = layer
            rules[offset + 1] = paint.argb
            paint.width?.let {
                if (it !in 0.001..64.0) return null
                rules[offset + 2] = (it * 1000 + 0.5).toInt()
            }
        }
        return rules
    }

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
 * Enable [lineNames] to append line anchors after point names, sharing the 64-name limit.
 * Specify 1..64 distinct layer names. Close polygon rings and preserve nonzero winding during fill.
 */
fun decodeVectorPaths(bytes: ByteArray, layers: List<String>, lineNames: Boolean = false): VectorPaths? =
    decodePathData(bytes, layers, lineNames, null)

// The gzip trailer only sizes scratch buffers. Native inflation checks both size and checksum.
internal fun ByteArray.vectorSizeHint(): Int {
    if (size < 18 || this[0] != 31.toByte() || this[1] != (-117).toByte()) return size
    var hint = 0
    for (i in 0..3) hint = hint or ((this[size - 4 + i].toInt() and 255) shl (8 * i))
    return hint.coerceIn(0, 2097152)
}

internal fun decodePathData(
    bytes: ByteArray, layers: List<String>, lineNames: Boolean, sidecar: ByteArray?,
): VectorPaths? {
    if (bytes.size > 2097152 || layers.size !in 1..64) return null
    val keys = StringBuilder()
    for (name in layers) {
        if (name.length >= 16384 - keys.length || name.isEmpty() || '\u0000' in name) return null
        keys.append(name).append('\u0000')
    }
    if (layers.distinct().size != layers.size) return null
    val encoded = keys.toString().encodeToByteArray()
    if (encoded.size > 16384) return null
    val labels = ByteArray(if (lineNames) 17409 else 16897)
    val output = FloatArray((bytes.vectorSizeHint() * 2).coerceIn(1024, 1048576))
    val used = if (sidecar == null) nativePaths(bytes, encoded, output, labels)
        else nativeFeatures(bytes, encoded, output, labels, sidecar)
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
    val values = if (sidecar == null) output else output.copyOf(write)
    return VectorPaths(values, write, layers.toList(), labels.unpackNames())
}

internal expect fun nativeIndexed(paths: FloatArray, length: Int, rules: IntArray, scale: Int, x: Int, y: Int, rgba: ByteArray): Int
