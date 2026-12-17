/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MirLabArtworkTest {
    @Test fun hybridUsesCompactPinUntilSelectedAndOtherIconsKeepTheirArtwork() {
        assertEquals(MirLabArtworkKind.Pin, mirLabArtworkKind("hybrid", selected = false))
        assertEquals(MirLabArtworkKind.Card, mirLabArtworkKind("hybrid", selected = true))
        for (selected in listOf(false, true)) {
            assertEquals(MirLabArtworkKind.Card, mirLabArtworkKind("card", selected))
            assertEquals(MirLabArtworkKind.Photo, mirLabArtworkKind("photo", selected))
            assertEquals(MirLabArtworkKind.Cluster, mirLabArtworkKind("cluster", selected))
            assertEquals(MirLabArtworkKind.Gps, mirLabArtworkKind("gps", selected))
            assertEquals(MirLabArtworkKind.Pin, mirLabArtworkKind("pin", selected))
            assertEquals(MirLabArtworkKind.Pin, mirLabArtworkKind("unknown", selected))
        }
    }

    @Test fun photoOrdinalsCycleThroughTheBundledOrderWithoutAnOutOfBoundsPath() {
        assertEquals("files/lab/photo0.jpg", mirLabPhotoPath("0"))
        assertEquals("files/lab/photo1.jpg", mirLabPhotoPath("1"))
        assertEquals("files/lab/photo2.jpg", mirLabPhotoPath("2"))
        assertEquals("files/lab/photo3.jpg", mirLabPhotoPath("3"))
        assertEquals("files/lab/photo0.jpg", mirLabPhotoPath("4"))
        assertEquals("files/lab/photo3.jpg", mirLabPhotoPath(Long.MAX_VALUE.toString()))
        assertNull(mirLabPhotoPath("-1"))
        assertNull(mirLabPhotoPath("photo1"))
        assertNull(mirLabPhotoPath("9223372036854775808"))
    }

    @Test fun artworkMotionFollowsTheReplayClockAndLoopsWithTheScene() {
        assertEquals(0f, mirLabArtworkPhase(-1))
        assertEquals(0f, mirLabArtworkPhase(0))
        assertEquals(.25f, mirLabArtworkPhase(600))
        assertEquals(.5f, mirLabArtworkPhase(1200))
        assertEquals(0f, mirLabArtworkPhase(2400))
        assertEquals(mirLabArtworkPhase(600), mirLabArtworkPhase(MirLabScene.PERIOD_MILLIS + 600))
    }

    @Test fun sharedGlyphSnapshotsReuseHitsAndEvictTheLeastRecentlyUsed() {
        val cache = MirLabGlyphCache<String, Int>(capacity = 2)
        assertEquals(1, cache.getOrCreate("pin at 1x") { 1 })
        assertEquals(2, cache.getOrCreate("pin at 2x") { 2 })
        assertEquals(1, cache.getOrCreate("pin at 1x") { error("Cached glyph was redrawn") })
        assertEquals(3, cache.getOrCreate("night pin at 1x") { 3 })
        assertEquals(1, cache.getOrCreate("pin at 1x") { error("Most recent glyph was evicted") })
        assertEquals(4, cache.getOrCreate("pin at 2x") { 4 })
    }
}
