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
}
