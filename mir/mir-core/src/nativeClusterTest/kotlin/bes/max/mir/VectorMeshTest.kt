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
import kotlin.test.assertIs

class VectorMeshTest {
    @Test fun highlyCompressedContoursUseExpandedSizeBudget() {
        // 10,000 copies of the two-point line below in one gzip tile.
        val tile = kotlin.io.encoding.Base64.decode(
            "H4sIAAAAAAAC/+3GsQ2AIBAAQKCA+BWxIlTGyvmsWMlJXMsBXOGuuvk+bZXI99X3GOWsW+pxJHd3d3d3d3d3d3d3d3d3d3d3d3d3" +
            "d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3" +
            "d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3" +
            "d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3d3f//wPcKMkQy9QBAA=="
        )
        val paths = requireNotNull(decodeVectorPaths(tile, listOf("r")))
        var count = 0
        paths.forEachPath { _, _, _, _ -> count++ }
        assertEquals(10000, count)
    }

    private val raw = byteArrayOf(26,19,120,2,10,1,114,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
    @Test fun overviewKeepsFractionalStrokeCoverageAndRejectsBadSizes() {
        val paths = requireNotNull(decodeVectorPaths(raw, listOf("r")))
        val style = VectorStyle(-1, listOf(VectorPaint("r", 0xff000000.toInt(), 1.0)))
        val image = requireNotNull(paths.renderOverview(style, 16))
        assertEquals(32 * 32 * 4, image.size)
        assertEquals(247, image[15 * 32 * 4].toInt() and 255)
        assertEquals(247, image[16 * 32 * 4].toInt() and 255)
        for (step in listOf(2, 4, 8, 16, 32, 64)) {
            val result = requireNotNull(paths.renderOverview(style, step))
            val side = 512 / step
            assertEquals(side * side * 4, result.size)
            val expected = (128 + (step - 1) * 255 + step / 2) / step
            assertEquals(expected, result[(side / 2) * side * 4].toInt() and 255)
        }
        for (step in listOf(-1, 0, 1, 3, 128)) {
            assertEquals(null, paths.renderOverview(style, step))
        }
        assertEquals(false, nativeRender(floatArrayOf(0f), 0, intArrayOf(0, 0, 0),
            1, 0, 0, 0, ByteArray(512 * 512 * 4)))
        assertEquals(null, paths.renderOverview(style, 16, 2, 2, 0))
    }

    @Test fun indexedCandidateUsesSamePaintOrderAndRejectsInvalidChildren() {
        val paths = requireNotNull(decodeVectorPaths(raw, listOf("r")))
        val style = VectorStyle(-1, listOf(VectorPaint("r", 0xff223344.toInt(), 6.0)))
        val bytes = requireNotNull(paths.indexed(style))
        fun word(i: Int) = (0..3).sumOf { (bytes[i+it].toInt() and 255) shl (8*it) }
        assertEquals(8 + word(0)*12 + word(4)*2, bytes.size)
        assertEquals(0x443322, word(8 + (word(0)-1)*12 + 8) and 0xffffff)
        assertEquals(null, paths.indexed(style, 2, 2, 0))
        assertEquals(null, paths.indexed(VectorStyle(-1, listOf(VectorPaint("missing", -1)))))
        assertEquals(512*512*4, paths.renderRgba(style)?.size)
    }

    @Test fun hidingLayerRestoresBackgroundWithoutDecodingAgain() {
        val paths = requireNotNull(decodeVectorPaths(raw, listOf("r")))
        val style = VectorStyle(-1, listOf(VectorPaint("r", 0xff000000.toInt(), 4.0)))
        val index = 256 * 512 * 4
        assertEquals(0, requireNotNull(paths.renderRgba(style))[index].toInt())
        assertEquals(-1, requireNotNull(paths.renderRgba(style.withVisibility("r", false)))[index].toInt())
    }

    @Test fun nativeContourPixelsRespectScaleAndPaintOrder() {
        val paths = requireNotNull(decodeVectorPaths(raw, listOf("r")))
        val paints = listOf(VectorPaint("r", 0xff223344.toInt(), 6.0), VectorPaint("r", 0xffffffff.toInt(), 2.0))
        val background = 0xff000000.toInt()
        val rgba = requireNotNull(paths.renderRgba(paints, background))
        fun red(y: Int) = rgba[512 * y * 4].toInt() and 255
        assertEquals(255, red(256))
        assertEquals(34, red(258))
        assertEquals(0, red(260))
        assertEquals(null, paths.renderRgba(paints, background, scale = 2, x = 2))
        assertEquals(null, paths.renderRgba(paints, 0))
        assertEquals(0, requireNotNull(paths.renderRgba(paints, background, 2, 1, 0))[256*512*4].toInt())
    }

    @Test fun lineLabelCarriesTheDirectionOfItsOwnedSegment() {
        val tile = byteArrayOf(26,34,120,2,10,1,114,40,16,18,14,18,2,0,0,24,2,34,6,9,0,16,10,32,0,
            26,4,110,97,109,101,34,3,10,1,65)
        val paths = requireNotNull(decodeVectorPaths(tile, listOf("r"), lineNames = true))
        assertEquals(VectorName("A", .5, .5, 1.0, 0.0), paths.names.single())
        assertEquals(emptyList(), requireNotNull(decodeVectorPaths(tile, listOf("r"))).names)
    }

    @Test fun densePathsPreserveBufferedTileCoordinatesAndKind() {
        val paths = requireNotNull(decodeVectorPaths(raw, listOf("water", "r")))
        val samples = mutableListOf<Float>()
        paths.forEachPath { layer, polygon, start, count ->
            assertEquals(1, layer)
            assertEquals(false, polygon)
            repeat(count) { samples.add(paths.x(start + it)); samples.add(paths.y(start + it)) }
        }
        assertEquals(listOf(0f, .5f, 1f, .5f), samples)
        assertEquals(null, decodeVectorPaths(raw.copyOf(raw.size - 1), listOf("r")))
    }

    private val rules = listOf(VectorPaint("水", 0), VectorPaint("r", 0x80445566.toInt(), 4.0))

    @Test
    fun keepsOrderColorAndCoordinates() {
        val mesh = assertIs<VectorMesh>(decodeVectorTile(raw, rules, 256))
        assertEquals(2, mesh.size)
        assertEquals(0x80445566.toInt(), mesh.color(0))
        assertEquals(1, mesh.drawId(1))
        assertEquals(setOf(126f, 130f), (0..2).map { mesh.y(0,it) }.toSet())
        assertEquals(0, assertIs<VectorMesh>(decodeVectorTile(byteArrayOf(), rules, 256)).size)
    }

    @Test
    fun reportsInvalidInputAndBudgetSeparately() {
        assertEquals(VectorFailure.Invalid, decodeVectorTile(raw.copyOf(5), rules, 256))
        assertEquals(VectorFailure.Limit, decodeVectorTile(raw, rules, 256, 1))
        assertEquals(VectorFailure.Limit, decodeVectorTile(ByteArray(1048577), rules, 256))
    }

    @Test
    fun projectIntoRotatedFrameAndReuseTextures() {
        val mesh = assertIs<VectorMesh>(decodeVectorTile(raw, rules, 256))
        val tile = VectorTileBatch(mesh)
        val a = ScenePoint(256.0, 0.0)
        val b = ScenePoint(256.0, 512.0)
        val c = ScenePoint(-256.0, 0.0)
        val first = tile.project(a, b, c)
        assertEquals(2, first.size)
        assertEquals(setOf(-4f,4f), first.flatMap { it.xy.toList().filterIndexed { i,_ -> i%2 == 0 } }.toSet())
        assertEquals(128f / 255, first[0].opacity)
        assertEquals(first.first().image, tile.project(a,b,c).last().image)
        assertEquals(first.first().xy[4], first.first().xy[6])
        assertEquals(first.first().xy[5], first.first().xy[7])
    }

    @Test
    fun gzipAndRawTilesShareOnePaintAndSkipInvisibleDraws() {
        val gzip = byteArrayOf(31, -117, 8, 0, 0, 0, 0, 0, 2, -1, -109, 18, -82, 96, -30, 98, 44, -46, 16, 16, -30, -110, 96, 82, 98, -29, 100, 16, -32, 82, 96, 0, 0, 61, 62, 35, -89, 21, 0, 0, 0)
        fun project(data: ByteArray, paints: List<VectorPaint>) =
            VectorTileBatch(assertIs<VectorMesh>(decodeVectorTile(data, paints, 256)))
                .project(ScenePoint(0.0, 0.0), ScenePoint(256.0, 0.0), ScenePoint(0.0, 256.0))
        val first = project(gzip, rules)
        val second = project(raw, listOf(VectorPaint("r", 0xff445566.toInt(), 2.0)))
        assertEquals(2, first.size)
        assertEquals(first.first().image, second.first().image)
        assertEquals(0, project(raw, listOf(VectorPaint("r", 0, 2.0))).size)
    }

    @Test
    fun namedAnchorsRespectHalfOpenTileBoundsAndUtf8() {
        val places = byteArrayOf(26, 64, 120, 2, 10, 5, 112, 108, 97, 99, 101, 40, -128, 32, 26, 4, 110, 97, 109, 101, 34, 14, 10, 12, -48, -104, -47, -126, -48, -80, -48, -69, -48, -72, -47, -113, 18, 13, 18, 2, 0, 0, 24, 1, 34, 5, 9, -128, 32, -128, 16, 18, 13, 18, 2, 0, 0, 24, 1, 34, 5, 9, -128, 64, -56, 1)
        val mesh = assertIs<VectorMesh>(decodeVectorTile(places, rules, 512))
        assertEquals(0, mesh.size)
        assertEquals(listOf(VectorName("Италия", 0.5, 0.25)), mesh.names)
    }
}
