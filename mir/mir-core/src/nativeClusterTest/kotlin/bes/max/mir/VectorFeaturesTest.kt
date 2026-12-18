/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

internal fun message(field: Int, vararg bytes: Int): ByteArray =
    message(field, ByteArray(bytes.size) { bytes[it].toByte() })

internal fun message(field: Int, data: ByteArray): ByteArray {
    val size = data.size
    require(size < 16384)
    val length = if (size < 128) byteArrayOf(size.toByte())
        else byteArrayOf((size or 128).toByte(), (size shr 7).toByte())
    return byteArrayOf(field.toByte()) + length + data
}

internal fun layer(name: String, records: ByteArray) =
    message(26, byteArrayOf(120, 2, 40, 16) + message(10, name.encodeToByteArray()) + records)

internal fun line(height: Int, tags: ByteArray = byteArrayOf()) =
    message(18, tags + byteArrayOf(24, 2) + message(34, 9, 0, height * 2, 10, 32, 0))

class VectorFeaturesTest {
    private val maximum = byteArrayOf(-1,-1,-1,-1,-1,-1,-1,-1,-1,1)
    private val raw = layer("r",
        line(8, byteArrayOf(8) + maximum + message(18, 0,0,1,1,2,2,3,3,4,4,5,5)) +
        line(4) + message(18, 24, 1, 34, 5, 17, 8, 8, 8, 0) +
        listOf("name", "open", "signed", "unsigned", "f", "d").fold(byteArrayOf()) { bytes, key ->
            bytes + message(26, key.encodeToByteArray())
        } + message(34, message(10, "Путь".encodeToByteArray())) + message(34, 56, 1) +
        message(34, 48, 3) + message(34, byteArrayOf(40) + maximum) +
        message(34, 21, 0, 0, 192, 63) + message(34, 25, 0, 0, 0, 0, 0, 0, 4, 64)
    )

    @Test fun keepsDictionaryTypesIdsAndPointGeometryWithoutAliasingInput() {
        val tile = requireNotNull(decodeVectorFeatures(raw, listOf("blank", "r"), lineNames = true))
        raw.fill(0)
        val (road, unnamed, point) = tile.features
        assertEquals(ULong.MAX_VALUE, road.id)
        assertNull(unnamed.id)
        assertEquals(1, unnamed.ordinal)
        assertEquals(16u, unnamed.extent)
        assertEquals(VectorKind.LINE, road.kind)
        assertEquals("Путь", tile.paths.names.single().text)
        assertEquals(mapOf(
            "name" to VectorValue.Text("Путь"), "open" to VectorValue.Flag(true),
            "signed" to VectorValue.Signed(-2), "unsigned" to VectorValue.Unsigned(ULong.MAX_VALUE),
            "f" to VectorValue.Float32(1.5f), "d" to VectorValue.Float64(2.5),
        ), road.properties)
        assertEquals(VectorKind.POINT, point.kind)
        val points = mutableListOf<Float>()
        point.forEachPath { start, count -> repeat(count) { points += point.x(start + it) } }
        assertEquals(listOf(.25f, .5f), points)
        assertEquals("r", point.layer)
    }

    @Test fun rejectsTruncationOversizeAndSmallSidecar() {
        assertNull(decodeVectorFeatures(raw.copyOf(raw.size - 1), listOf("r")))
        assertNull(decodeVectorFeatures(ByteArray(2097153), listOf("r")))
        assertNull(decodeVectorFeatures(raw, listOf("r", "r")))
        assertTrue(nativeFeatures(raw, byteArrayOf(114,0), FloatArray(64), ByteArray(16897), ByteArray(8)) < 0)
    }

    @Test fun highlightIsLocalToOneFeatureAndDoesNotMutateTheOriginalDrawing() {
        val tile = requireNotNull(decodeVectorFeatures(raw, listOf("r")))
        val drawing = tile.evaluate(VectorStyle(-1, listOf(VectorPaint("r", 0xff000000.toInt(), 4.0))))
        val highlighted = drawing.highlight(tile.features.first(), 0xffff0000.toInt())
        val changed = requireNotNull(highlighted.renderRgba())
        assertEquals(-1, changed[256*2048].toInt())
        assertEquals(0, changed[128*2048].toInt())
        assertEquals(0, requireNotNull(drawing.renderRgba())[256*2048].toInt())
        val other = requireNotNull(decodeVectorFeatures(raw, listOf("r")))
        assertFailsWith<IllegalArgumentException> { drawing.highlight(other.features.first(), -1) }
    }

    @Test fun recolorsWithoutDecodingAndPreservesOrderedFilteredPaths() {
        val tile = requireNotNull(decodeVectorFeatures(raw, listOf("r")))
        raw.fill(0)
        val black = 0xff000000.toInt()
        val red = 0xffff0000.toInt()
        val road = VectorPaint("r", black, 6.0)
        val plain = VectorStyle(-1, listOf(road))
        assertSame(tile.paths, tile.evaluate(plain).contours()!!.paths)
        val base = VectorRule(road, VectorFilter.Has("name"))
        val stripe = VectorRule(VectorPaint("r", red, 1.0), VectorFilter.Equal("open", VectorValue.Flag(true)),
            minZoom = 3.0, maxZoom = 6.0, width = VectorWidth(3.0, 1.0, 5.0, 5.0))
        val wrongType = VectorRule(road, VectorFilter.Equal("open", VectorValue.Signed(1)))
        val style = VectorFeatureStyle(-1, listOf(base, stripe, wrongType))
        val drawing = tile.evaluate(style, 4.5)
        val pair = requireNotNull(drawing.contours())
        assertEquals(listOf(6.0, 4.0), pair.style.paints.map { it.width })
        val pixels = requireNotNull(drawing.renderRgba())
        fun rgb(y: Int) = pixels.slice(y*2048 until y*2048 + 3).map { it.toInt() and 255 }
        assertEquals(listOf(255,255,255), rgb(128))
        assertEquals(listOf(255,0,0), rgb(256))
        assertEquals(listOf(0,0,0), rgb(258))
        assertEquals(1, tile.evaluate(style, 6.0).contours()!!.style.paints.size)
        assertEquals(0, tile.evaluate(style.withVisibility("r", false), 3.0).contours()!!.style.paints.size)
        val night = style.recolor(black, listOf(-1, black, -1))
        val mid = style.interpolate(night, .5)
        assertEquals(0xff808080.toInt(), tile.evaluate(mid, 3.0).contours()!!.style.background)
        assertEquals(red, drawing.contours()!!.style.paints.last().argb)
        assertFailsWith<IllegalArgumentException> { style.interpolate(VectorFeatureStyle(-1, listOf(base)), .5) }
        assertFailsWith<IllegalArgumentException> { tile.evaluate(style, Double.NaN) }
    }
}
