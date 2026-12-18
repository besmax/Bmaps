/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.vector

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VectorLabelTest {
    private val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)

    @Test
    fun shapesWholeRunsAndPreservesCombiningMarks() {
        val label = assertNotNull(shapeLabel(measurer, "Cafe\u0301", 24f, 256))
        assertTrue(label.baseline in 1f..label.height.toFloat())
        assertEquals(label.width * label.height * 4, label.rgba.size)
        assertTrue(label.rgba.indices.any { it % 4 == 3 && label.rgba[it].toInt() != 0 })
        assertEquals(label.width, assertNotNull(shapeLabel(measurer, "Café", 24f, 256)).width)
        val arabic = assertNotNull(shapeLabel(measurer, "سلام", 24f, 256))
        assertTrue(arabic.rtl && !label.rtl)
    }

    @Test
    fun rejectsOutOfBudgetTextBeforeRasterAllocation() {
        assertNull(shapeLabel(measurer, " ", 24f, 256))
        assertNull(shapeLabel(measurer, "City\nHall", 24f, 256))
        assertNull(shapeLabel(measurer, "Town", Float.NaN, 256))
        assertNull(shapeLabel(measurer, "Street", 24f, 8))
        assertNull(shapeLabel(measurer, "A".repeat(4096), 12f, 256))
    }

    @Test
    fun makesBoundedPremultipliedLabelWithHalo() {
        val image = assertNotNull(vectorNameTexture(measurer, "Italia", 22f))
        val data = image.rgba
        assertTrue(data.indices.any { it % 4 == 0 && data[it].toInt() == -1 })
        assertTrue(data.indices.any { it % 4 == 0 && data[it] in 1..60 && data[it+3].toInt() == -1 })
        for (i in data.indices step 4) for (c in 0..2) {
            assertTrue((data[i+c].toInt() and 255) <= (data[i+3].toInt() and 255))
        }
        assertNull(vectorNameTexture(measurer, "A".repeat(500), 32f))
    }
}
