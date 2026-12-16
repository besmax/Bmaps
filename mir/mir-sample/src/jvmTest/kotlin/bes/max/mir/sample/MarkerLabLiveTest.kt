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
import kotlin.test.assertNull

class MarkerLabLiveTest {
    @Test
    fun updateOnlySelectedArtworkAndTimeItsFirstMatchingDraw() {
        val gallery = LabGallery<ThumbnailKey>(60)
        fun paint() = gallery.frame().map { gallery.image(it.slot) { key -> key } }
        val before = paint()
        gallery.toggle()
        gallery.advance(300)
        gallery.tap(0.0, -30.0)
        val live = LabLive()
        live.change(gallery, 1_000L)
        val after = paint()
        assertEquals(before[0], after[0])
        assertEquals(before[1].copy(revision = 1L), after[1])
        assertEquals(before[2], after[2])
        assertEquals("Lake", gallery.selected)
        assertEquals(4L, gallery.fills)
        live.drawn(before[1], 1_050L)
        live.drawn(after[2], 1_100L)
        assertNull(live.latencyNanos)
        live.drawn(after[1], 1_250L)
        live.drawn(after[1], 2_000L)
        assertEquals(250L, live.latencyNanos)
    }

    @Test
    fun rapidChangesCoalesceAndChargeOnlyRealRasterWork() {
        val gallery = LabGallery<String>(60)
        val live = LabLive()
        live.change(gallery, 20L)
        live.change(gallery, 40L)
        val slot = gallery.frame().last().slot
        assertEquals(2L, slot.photo.thumbnail.revision)
        assertEquals(1L, live.superseded)
        var clock = 70L
        repeat(2) {
            gallery.image(slot) { live.raster({ clock }) { clock += 17; "pixels" } }
        }
        live.drawn(slot.photo.thumbnail, 100L)
        assertEquals(60L, live.latencyNanos)
        assertEquals(17L, live.rasterNanos)
        assertEquals(1L, gallery.fills)
    }
}
