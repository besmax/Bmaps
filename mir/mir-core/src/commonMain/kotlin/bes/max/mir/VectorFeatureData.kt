/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal expect fun nativeFeatures(
    bytes: ByteArray, names: ByteArray, output: FloatArray, labels: ByteArray, sidecar: ByteArray,
): Int

/** Geometry stored by a single source feature. */
enum class VectorKind {
    /** One point or a multipoint. */
    POINT,
    /** One or more open line strings. */
    LINE,
    /** Implicitly closed rings in source winding order. */
    POLYGON,
}

/** A typed source attribute. Signed MVT integers share one representation. */
sealed interface VectorValue {
    /** Original value without string or numeric coercion. */
    val value: Any

    /** UTF-8 string. */
    data class Text(
        /** Decoded text. */
        override val value: String,
    ) : VectorValue

    /** Boolean attribute. */
    data class Flag(
        /** Original flag. */
        override val value: Boolean,
    ) : VectorValue

    /** Signed integer, including zigzag-encoded values. */
    data class Signed(
        /** Signed 64-bit value. */
        override val value: Long,
    ) : VectorValue

    /** Unsigned integer. */
    data class Unsigned(
        /** Unsigned 64-bit value. */
        override val value: ULong,
    ) : VectorValue

    /** Single-precision number. */
    data class Float32(
        /** Original 32-bit value. */
        override val value: Float,
    ) : VectorValue

    /** Double-precision number. */
    data class Float64(
        /** Original 64-bit value. */
        override val value: Double,
    ) : VectorValue
}

/** One source feature, identified within its tile by [layer] and [ordinal]. */
class VectorFeature internal constructor(
    /** Source layer name. */
    val layer: String,
    /** Zero-based source order within [layer], including points. */
    val ordinal: Int,
    /** Optional source ID. Multiple features may have the same ID. */
    val id: ULong?,
    /** Source coordinate units per tile side. */
    val extent: UInt,
    /** Source geometry type. */
    val kind: VectorKind,
    /** Typed attributes in source order. The first occurrence of a repeated key wins. */
    val properties: Map<String, VectorValue>,
    private val coordinates: FloatArray,
    private val first: Int,
    private val end: Int,
) {
    /** Visit each path in source order. Read `count` points beginning at `start` via [x] and [y].
     * Multipoints form a single path. Polygon rings omit the closing vertex.
     */
    fun forEachPath(visit: (start: Int, count: Int) -> Unit) {
        if (kind == VectorKind.POINT) {
            visit(0, coordinates.size / 2)
            return
        }
        var offset = first
        while (offset < end) {
            val count = coordinates[offset + 1].toInt()
            visit(offset / 2 + 1, count)
            offset += 2 + 2 * count
        }
    }

    /** Horizontal tile fraction at an index from [forEachPath], including the tile buffer. */
    fun x(index: Int): Float = coordinates[2 * index]

    /** Downward tile fraction at an index from [forEachPath], including the tile buffer. */
    fun y(index: Int): Float = coordinates[2 * index + 1]
}

/** Decoded geometry and attributes owned independently of the encoded source. */
class VectorFeatures internal constructor(
    /** Line and polygon contours shared with [features], plus optional label anchors. */
    val paths: VectorPaths,
    /** Requested layer order, then source order within each layer. */
    val features: List<VectorFeature>,
    /** Estimated resident bytes for cache accounting, counting shared contours once. */
    val estimatedBytes: Int,
)

/** Decode the requested layers once on a worker, with the same input and name rules as [decodeVectorPaths].
 * Points and contours share the 1,048,576-float limit. Returns null on malformed data or exhausted
 * budgets, including an 8 MiB metadata buffer and a 20 MiB estimated resident limit.
 */
fun decodeVectorFeatures(bytes: ByteArray, layers: List<String>, lineNames: Boolean = false): VectorFeatures? {
    if (bytes.size > 2097152 || layers.size !in 1..64) return null
    // A one-byte dictionary index or point delta expands to at most one four-byte word.
    val sidecar = ByteArray((4 + 4 * bytes.vectorSizeHint()).coerceIn(1024, 8388608))
    val paths = decodePathData(bytes, layers, lineNames, sidecar) ?: return null
    return FeatureReader(sidecar, paths).read(layers)
}

private class FeatureReader(private val bytes: ByteArray, private val paths: VectorPaths) {
    private var offset = 0
    private var pathOffset = 0
    private var charge = 128 + paths.values.size * 4 + paths.names.sumOf { 96 + it.text.length * 2 }

    fun read(layers: List<String>): VectorFeatures? {
        val end = word()
        if (end !in 4..bytes.size) return null
        charge += layers.sumOf { 64 + it.length * 2 }
        val features = buildList<VectorFeature> {
            while (offset < end) {
                val layer = layers[word()]
                val extent = word().toUInt()
                val keyCount = word()
                val valueCount = word()
                val featureCount = word()
                if (!reserve(64 * keyCount + 40 * valueCount + 112 * featureCount)) return null
                val keys = Array(keyCount) { text() }
                val values = Array(valueCount) { value() }
                repeat(featureCount) { ordinal ->
                    add(feature(layer, ordinal, extent, keys, values) ?: return null)
                }
            }
        }
        if (offset != end || pathOffset != paths.length || charge > 20 * 1024 * 1024) return null
        return VectorFeatures(paths, features, charge)
    }

    private fun feature(
        layer: String, ordinal: Int, extent: UInt, dictionaryKeys: Array<String>, dictionaryValues: Array<VectorValue>,
    ): VectorFeature? {
        val flags = byte()
        val kind = VectorKind.entries[(flags and 127) - 1]
        val id = if (flags and 128 != 0) wide().toULong() else null
        val pairs = word()
        if (pairs > 0 && !reserve(128 + 64 * pairs)) return null
        val properties: Map<String, VectorValue> = if (pairs == 0) emptyMap() else buildMap(pairs) {
            repeat(pairs) {
                val key = dictionaryKeys[word()]
                val value = dictionaryValues[word()]
                if (!containsKey(key)) put(key, value)
            }
        }
        val count = word()
        if (kind == VectorKind.POINT) {
            if (!reserve(24 + count * 8)) return null
            val points = FloatArray(count * 2) { Float.fromBits(word()) }
            return VectorFeature(layer, ordinal, id, extent, kind, properties, points, 0, points.size)
        }
        val first = pathOffset
        repeat(count) {
            pathOffset += 2 + paths.values[pathOffset + 1].toInt() * 2
        }
        return VectorFeature(layer, ordinal, id, extent, kind, properties, paths.values, first, pathOffset)
    }

    private fun reserve(size: Int): Boolean {
        charge += size
        return charge <= 20 * 1024 * 1024
    }

    private fun value(): VectorValue = when (byte()) {
        1 -> {
            charge += 48
            VectorValue.Text(text())
        }
        2 -> VectorValue.Float32(Float.fromBits(word()))
        3 -> VectorValue.Float64(Double.fromBits(wide()))
        4 -> VectorValue.Signed(wide())
        5 -> VectorValue.Unsigned(wide().toULong())
        6 -> VectorValue.Flag(byte() != 0)
        else -> error("Unknown native vector value")
    }

    private fun text(): String {
        val length = word()
        val start = offset
        offset += length
        charge += 2 * length
        return bytes.decodeToString(start, offset)
    }

    private fun byte(): Int = bytes[offset++].toInt() and 255

    private fun word(): Int = byte() or (byte() shl 8) or (byte() shl 16) or (byte() shl 24)

    private fun wide(): Long = (word().toLong() and 0xffffffffL) or (word().toLong() shl 32)
}
