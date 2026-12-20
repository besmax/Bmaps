/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PoiIconPagesTest {
    private val fallback = TextureImage(2, 2, ByteArray(16) { -1 })

    @Test fun missingAndMalformedSpritesUseTheFallbackWithoutCreatingUnboundedKeys() {
        val pages = PoiIconPages(listOf("cafe", "missing", "bad"), fallback) {
            when (it) {
                "cafe" -> TextureImage(2, 2, ByteArray(16) { 80 })
                "bad" -> TextureImage(2, 2, ByteArray(2))
                else -> null
            }
        }
        val cafe = pages.region("cafe")
        val missing = pages.region("missing")
        val unknown = pages.region("unknown")
        assertSame(cafe.image, missing.image)
        assertSame(unknown.image, pages.region("never-seen").image)
        fun red(region: PoiIconRegion): Int {
            val x = (region.left * region.image.width).toInt()
            val y = (region.top * region.image.height).toInt()
            return region.image.rgba[(y * region.image.width + x) * 4].toInt()
        }
        assertEquals(80, red(cafe))
        assertEquals(-1, red(unknown))
        assertEquals(-1, red(missing))
        assertEquals(-1, red(pages.region("bad")))
        assertEquals(0, cafe.image.rgba.first().toInt())
    }

    @Test fun oversizedCatalogsCellsAndDuplicateKeysFailBeforeLoadingArtwork() {
        fun pages(keys: List<String>, image: TextureImage) = PoiIconPages(keys, image) {
            error("Loading must be lazy")
        }
        assertFailsWith<IllegalArgumentException> { pages(List(256) { it.toString() }, fallback) }
        assertFailsWith<IllegalArgumentException> { pages(listOf("cafe", "cafe"), fallback) }
        assertFailsWith<IllegalArgumentException> { pages(emptyList(), TextureImage(65, 65, ByteArray(65 * 65 * 4))) }
        val catalog = mutableListOf("cafe")
        val borrowed = PoiIconPages(catalog, fallback) { key ->
            assertEquals("cafe", key)
            fallback
        }
        catalog.clear()
        assertTrue(borrowed.region("cafe").left > borrowed.region("unknown").left)
    }

    @Test fun recyclingOldPagesPreservesInFlightPixelsAndRecentPageIdentity() {
        val keys = (1..16).map { it.toString() }
        val pages = PoiIconPages(keys, fallback) { fallback }
        val old = pages.region("1").image
        val snapshot = old.rgba.copyOf()
        val second = pages.region("4").image
        assertSame(old, pages.region("2").image)
        pages.region("8")
        assertNotSame(second, pages.region("4").image)
        assertNotSame(old, pages.region("1").image)
        assertContentEquals(snapshot, old.rgba)
        assertTrue(old.rgba.size <= 2 * 2 * 66 * 66 * 4)
    }
}
