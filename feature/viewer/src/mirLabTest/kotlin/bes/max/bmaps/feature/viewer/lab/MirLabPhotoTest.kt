/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.*
import kotlin.test.*

class MirLabPhotoTest {
    @Test fun galleryOpensOnlyForCompositePhotosAndMatchesTheFourSourceImages() {
        for (index in 0 until 28) {
            val pages = labPhotoPages(index.toString())
            if (index % 7 < 4) assertEquals(listOf("files/lab/photo${index % 4}.jpg"), pages)
            else assertEquals(List(4) { "files/lab/photo$it.jpg" }, pages)
        }
        assertTrue(labPhotoPages("invalid").isEmpty())
    }


    @Test fun allShapesAndGroupsAreUsedWithStableTextures() {
        val art = MirLabNativeArt(emptyList())
        val photos = List(7) { art.photoMarker(it, 92f) }
        assertEquals(7, photos.map { it.image }.distinct().size)
        for (i in photos.indices) {
            assertSame(photos[i].image, art.photoMarker(i + 28, 121f).image)
            assertEquals(92f, photos[i].sizePx)
        }
    }
}
