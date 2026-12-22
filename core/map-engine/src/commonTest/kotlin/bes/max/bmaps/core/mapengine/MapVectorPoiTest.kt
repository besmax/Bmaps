/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.vector.MapVectorPoi
import bes.max.bmaps.core.mapengine.vector.PlacedVectorPoi
import bes.max.bmaps.core.mapengine.vector.mapPoiCategory
import bes.max.bmaps.core.mapengine.vector.vectorPoiDraws
import bes.max.bmaps.core.mapengine.vector.vectorPoiPages
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MapVectorPoiTest {
    private val camera = MapCameraSnapshot(
        1, TilePyramid(ZoomRange(0, 0)), MapViewport(scale = 2.0), MapWindow(.25,.25,.75,.75),
        IntSize(100, 80), fitScale = 1.0, maxScale = 16.0,
    )
    private val pages = vectorPoiPages()
    private val cafe = MapVectorPoi("food", MapPoint(.5,.5), .7f)

    @Test fun hiddenAndOffscreenIconsDoNotSpendTheCandidateBudget() {
        val hospital = cafe.copy(category = "health")
        val hidden = List(2048) { cafe } + List(2048) { hospital.copy(point = MapPoint(.1,.1)) }
        val draws = vectorPoiDraws(hidden + hospital, camera, emptyList(), setOf("health"), 16f, pages)
        assertEquals(hospital, draws.single().poi)
    }

    @Test fun roundedLastPixelStaysInsideItsAtlasSlot() {
        val draw = MirGraphicsQuad(MirPixels(2,2,ByteArray(16) { -1 }),
            floatArrayOf(0f,0f,16f,0f,16f,16f,0f,16f), 1f,
            floatArrayOf(.5f,.5f,1f,.5f,1f,1f,.5f,1f))
        val inside = Float.fromBits(16f.toBits() - 1)
        assertTrue(PlacedVectorPoi(cafe, draw).contains(inside, inside))
    }

    @Test fun filtersAndOverlapsOnlyReturnDisplayedSources() {
        val unknown = cafe.copy(category = "other", point = MapPoint(.68,.5))
        val entries = listOf(cafe, cafe.copy(category = "health"), unknown)
        val all = vectorPoiDraws(entries, camera, emptyList(), null, 16f, pages)
        assertEquals(listOf(cafe, unknown), all.map { it.poi })
        assertEquals(.7f, all.first().draw.opacity)
        val filtered = vectorPoiDraws(entries, camera, listOf(all.first().draw), setOf("other","food"), 16f, pages)
        assertEquals(listOf(unknown), filtered.map { it.poi })
        assertTrue(vectorPoiDraws(entries, camera, emptyList(), emptySet(), 16f, pages).isEmpty())
    }

    @Test fun screenScaleChangesFootprintAndCollisionWithoutAllocatingANewPage() {
        val inputs = listOf(cafe, cafe.copy(point = MapPoint(.63,.5)))
        val small = vectorPoiDraws(inputs, camera, emptyList(), null, 12f, pages)
        val large = vectorPoiDraws(inputs, camera, emptyList(), null, 32f, pages)
        assertEquals(2, small.size)
        assertEquals(1, large.size)
        assertSame(small.first().draw.image, large.single().draw.image)
        assertEquals(32f, large.single().draw.xy[2] - large.single().draw.xy[0])
    }

    @Test fun pickingFollowsTheScaledArtworkInsideItsAtlasSlot() {
        for (category in listOf("food", "health", "other")) {
            val item = vectorPoiDraws(listOf(cafe.copy(category = category)), camera, emptyList(), null, 32f, pages).single()
            assertTrue(item.contains(50f, 40f))
            assertTrue(!item.contains(35f, 25f))
            assertTrue(!item.contains(66f, 40f))
        }
    }

    @Test fun denseFramesShowAllSeparatedIconsAndShareTwoTexturePages() {
        val categories = listOf("food", "lodging", "transport", "health", "outdoors", "shopping", "other")
        val visible = List(100) {
            cafe.copy(category = categories[it % categories.size],
                point = MapPoint(.27 + it % 10 * .049, .27 + it / 10 * .049))
        }
        val draws = vectorPoiDraws(visible, camera.copy(layout = IntSize(512, 512)), emptyList(), null, 16f, pages)
        assertEquals(visible, draws.map { it.poi })
        assertEquals(2, draws.distinctBy { it.draw.image }.size)
    }

    @Test fun savedBoundsAndOpacityExcludeInvisibleIcons() {
        val clipped = camera.copy(pyramid = camera.pyramid.copy(contentBounds = MapWindow(.49,.2,.9,.8)))
        assertTrue(vectorPoiDraws(listOf(cafe), clipped, emptyList(), null, 16f, pages).isEmpty())
        assertTrue(vectorPoiDraws(listOf(cafe.copy(opacity = 0f)), camera, emptyList(), null, 16f, pages).isEmpty())
        assertEquals("food", mapPoiCategory("restaurant"))
        assertEquals("other", mapPoiCategory(null))
    }
}
