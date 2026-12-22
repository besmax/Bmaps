/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.*
import kotlin.test.*

class FieldSourceTest {
    @Test fun switchingBetweenBundledSourcesResetsScene() {
        val comparison = LabComparison()
        val initial = MapViewport(scale = 2.4)
        val world = comparison.workspace(initial)
        comparison.select(LabSource(null, "Innsbruck", field = true))
        val field = comparison.workspace(initial)
        assertNotSame(world, field)
        assertEquals(MapGraphicsMode.Terrain, field.options.value.graphics)
        comparison.select(LabSource(null, "World"))
        assertEquals(MapGraphicsMode.Off, comparison.workspace(initial).options.value.graphics)
    }

    @Test fun boundedScene() {
        val data = mutableListOf<Byte>()
        fun word(n: Int) { for (shift in 24 downTo 0 step 8) data.add((n ushr shift).toByte()) }
        word(0x4d495231)
        word(8709)
        word(5743)
        word(5000f.toBits())
        word(0)
        word(2)
        repeat(1369) { word(0) }
        listOf(.2f,.3f,.4f,.5f).forEach { word(it.toBits()) }
        repeat(9) {
            word(24)
            word(0x89504e47.toInt())
            word(0x0d0a1a0a)
            word(13)
            word(0x49484452)
            word(384)
            word(384)
        }
        val bytes = data.toByteArray()
        assertNotNull(readField(bytes).terrain)
        assertFailsWith<IllegalArgumentException> { readField(bytes.copyOf(bytes.size-1)) }
        assertFailsWith<IllegalArgumentException> { readField(bytes + 0.toByte()) }
        bytes[16] = 127
        assertFailsWith<IllegalArgumentException> { readField(bytes) }
    }
}
