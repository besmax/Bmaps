/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.test.Test
import kotlin.test.assertEquals

class RevisionPatchTest {
    @Test
    fun encodesLowBytesAndChecksumInCanvasOrder() {
        val expected = "GR00010010001101000101011001110000" + "10"
        val actual = (0..35).map { revisionCell(0x71123456L, it) }.joinToString("")
        assertEquals(expected, actual)
        assertEquals("GR" + "0".repeat(32) + "10", (0..35).map { revisionCell(1L shl 24, it) }.joinToString(""))
    }
}
