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
    private val raw = byteArrayOf(26,19,120,2,10,1,114,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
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
}
