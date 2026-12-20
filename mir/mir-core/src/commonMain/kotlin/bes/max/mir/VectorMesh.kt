/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/** A source-layer paint evaluated at the caller's current zoom.
 * @property layer Exact MVT source-layer name.
 * @property argb Straight-alpha color.
 * @property width Line width in tile pixels, or null for polygon fill.
 */
data class VectorPaint(val layer: String, val argb: Int, val width: Double? = null)

/** Atomic result of one local tile decode. */
sealed interface VectorResult

/** Decode failures never expose a partial mesh. */
enum class VectorFailure : VectorResult {
    /** Malformed tile, unsupported geometry or invalid paint. */
    Invalid,
    /** Exceeded the input, work or output budget. */
    Limit,
}

/** An MVT label owned by this tile.
 * @property text UTF-8 name supplied by the source.
 * @property x Horizontal fraction in [0, 1), increasing rightwards.
 * @property y Vertical fraction in [0, 1), increasing downwards.
 */
data class VectorName(
    val text: String, val x: Double, val y: Double,
    /** Horizontal length of the chosen segment in tile units, zero for a point. */
    val dx: Double = 0.0,
    /** Vertical length of the chosen segment in tile units, zero for a point. */
    val dy: Double = 0.0,
    /** Connected line fragment returned by [namesForChild], empty for a point or legacy anchor. */
    val path: List<VectorNamePoint> = emptyList(),
    /** Source layer of an identified line fragment. */
    val layer: String? = null,
)

/** Owned tile-local triangles in paint order. Indices start at zero. */
class VectorMesh internal constructor(
    private val values: FloatArray,
    private val colors: IntArray,
    /** Side length of the tile in local pixels. */
    val pixels: Int,
    /** Up to 64 names from point features in source order. */
    val names: List<VectorName>,
) : VectorResult {
    /** Number of triangles. */
    val size: Int get() = values.size / 9

    /** Straight-alpha ARGB of a triangle's paint. */
    fun color(index: Int): Int = colors[values[offset(index)].toInt()]

    /** ID shared by all triangles of this draw within this tile. */
    fun drawId(index: Int): Int = values[offset(index) + 1].toInt()

    /** Coverage multiplier, separate from paint alpha. */
    fun coverage(index: Int): Float = values[offset(index) + 2]

    /** Horizontal coordinate of corner 0, 1 or 2. */
    fun x(index: Int, corner: Int): Float = values[offset(index, corner) + 3]

    /** Vertical coordinate of corner 0, 1 or 2, increasing downwards. */
    fun y(index: Int, corner: Int): Float = values[offset(index, corner) + 4]

    private fun offset(index: Int, corner: Int = 0): Int {
        require(index in 0 until size && corner in 0..2)
        return index * 9 + corner * 2
    }
}

/** Decode raw or gzip MVT on a worker thread with the Mir native library loaded.
 * Pass up to 1 MiB, 1..64 ordered paints, 1..16384 pixels and 1..131072 triangles.
 * The caller may release the input immediately after the call.
 */
fun decodeVectorTile(
    bytes: ByteArray,
    paints: List<VectorPaint>,
    pixels: Int,
    maxTriangles: Int = 8192,
): VectorResult {
    if (bytes.size > 1048576 || paints.size > 64 || maxTriangles > 131072) return VectorFailure.Limit
    if (paints.isEmpty() || pixels !in 1..16384 || maxTriangles < 1) return VectorFailure.Invalid
    val rules = paints.toList()
    val names = StringBuilder()
    for (paint in rules) {
        if (paint.layer.length >= 16384 - names.length) return VectorFailure.Limit
        if (paint.layer.isEmpty() || '\u0000' in paint.layer ||
            paint.width?.let { it !in 0.0..4096.0 } == true) return VectorFailure.Invalid
        names.append(paint.layer).append('\u0000')
    }
    val encoded = names.toString().encodeToByteArray()
    if (encoded.size > 16384) return VectorFailure.Limit
    val widths = DoubleArray(rules.size) { rules[it].width ?: -1.0 }
    val output = FloatArray(maxTriangles * 9)
    val labels = ByteArray(1 + 64 * 264)
    val count = nativeMesh(bytes, encoded, widths, pixels, output, labels)
    return when (count) {
        -2 -> VectorFailure.Limit
        in 0..maxTriangles -> VectorMesh(if (count == maxTriangles) output else output.copyOf(count * 9), IntArray(rules.size) { rules[it].argb }, pixels, labels.unpackNames())
        else -> VectorFailure.Invalid
    }
}

internal fun ByteArray.unpackNames(): List<VectorName> {
    fun unit(offset: Int): Double {
        var value = 0L
        for (i in 0..3) value = value or ((this[offset + i].toLong() and 255) shl (i * 8))
        return value / 4294967296.0
    }
    return buildList {
        for (i in 0 until this@unpackNames[0].toInt()) {
            val offset = 1 + 264 * i
            val length = this@unpackNames[offset + 8].toInt() and 255
            val text = this@unpackNames.decodeToString(offset + 9, offset + 9 + length)
            if (text.isNotBlank() && text.none { it.isISOControl() }) {
                fun delta(at: Int): Double {
                    if (this@unpackNames.size != 17409) return 0.0
                    var bits = 0
                    for (j in 0..3) bits = bits or ((this@unpackNames[at+j].toInt() and 255) shl (8*j))
                    return Float.fromBits(bits).toDouble()
                }
                val axis = 16897 + 8*i
                add(VectorName(text, unit(offset), unit(offset + 4), delta(axis), delta(axis+4)))
            }
        }
    }
}

internal expect fun nativeMesh(bytes: ByteArray, names: ByteArray, widths: DoubleArray, pixels: Int, output: FloatArray, labels: ByteArray): Int
