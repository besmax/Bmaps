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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkerLabGalleryTest {
    @Test
    fun pickingReversesTheVisibleFanAndClippingDoesNotRefillTheCache() {
        val gallery = LabGallery<String>(60)
        fun paint() = gallery.frame().map { gallery.image(it.slot) { key -> key.key } }
        assertEquals(listOf("Dunes", "Lake", "Peak"), paint())
        assertFalse(gallery.tap(200.0, 0.0))
        assertTrue(gallery.tap(0.0, 0.0))
        assertTrue(gallery.expanded)
        assertEquals("Peak", gallery.selected)
        gallery.advance(150)
        val halfway = gallery.frame()
        gallery.toggle()
        assertEquals(halfway, gallery.frame())
        gallery.advance(150)
        assertEquals(0.0, gallery.frame().first().y)
        gallery.toggle()
        gallery.advance(300)
        gallery.nextClip()
        assertEquals(PhotoClip.Circle, gallery.clip)
        assertFalse(gallery.tap(29.0, -59.0))
        assertTrue(gallery.tap(-60.0, -15.0))
        assertEquals("Dunes", gallery.selected)
        paint()
        assertEquals(3L, gallery.fills)
    }
}
