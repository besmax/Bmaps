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

class VectorStyleTest {
    @Test fun equivalentFeatureStylesShareACacheKey() {
        val road = VectorRule(VectorPaint("road", -1, 2.0))
        val style = VectorFeatureStyle(-1, listOf(road))
        val restored = style.withVisibility("road", false).withVisibility("road", true)
        assertEquals(style, restored)
        assertEquals(style.hashCode(), restored.hashCode())
        assertEquals(style, VectorFeatureStyle(-1, listOf(road)))
    }

    @Test fun visibilityRestoresRepeatedPaintsInOrderAndSnapshotsCallerInput() {
        val road = VectorPaint("road", 0xffc7af88.toInt(), 4.0)
        val water = VectorPaint("water", 0xff91baca.toInt())
        val original = listOf(road, water, road.copy(width = 2.0))
        val rules = original.toMutableList()
        val day = VectorStyle(0xffffffff.toInt(), rules)
        rules.clear()
        val hidden = day.withVisibility("road", false)
        assertEquals(listOf(water), hidden.paints)
        assertEquals(original, day.paints)
        assertEquals(original, hidden.withVisibility("road", true).paints)
        assertFailsWith<IllegalArgumentException> { day.withVisibility("unknown", false) }
        assertFailsWith<IllegalArgumentException> { VectorStyle(0, original) }
        assertFailsWith<IllegalArgumentException> { VectorStyle(-1, listOf(road.copy(width = Double.NaN))) }
    }
}
