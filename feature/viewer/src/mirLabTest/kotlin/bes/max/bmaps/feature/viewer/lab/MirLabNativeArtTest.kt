/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.MapMarkerPose
import bes.max.bmaps.core.mapengine.overlay.MapPhotoLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MirLabNativeArtTest {
    @Test
    fun presetsUseTheSharedTimelineAndKeepTheirTexturesOnPauseAndRetarget() {
        val catalog = MirLabNativeArt(emptyList())
        for (preset in MirLabMotionPreset.entries) {
            val middle = catalog.animate(preset, .4f)
            assertEquals(middle, catalog.animate(preset, .4f))
            assertEquals(catalog.animate(preset, 1f), catalog.animate(preset, .1f, reducedMotion = true))
            assertEquals(middle, catalog.animate(preset, 0f, from = middle))
        }
        val moving = catalog.animate(MirLabMotionPreset.MOVE, .5f)
        assertTrue(moving.pose.offsetX > 0f)
        val turning = catalog.animate(MirLabMotionPreset.ROTATE, .5f, from = moving)
        assertSame(moving.image, turning.image)
        assertTrue(turning.pose.offsetX in 0f..moving.pose.offsetX)
        assertEquals(180f, turning.pose.rotationDegrees, .01f)
        val end = catalog.animate(MirLabMotionPreset.ORBIT, 1f)
        assertEquals(MapMarkerPose(), end.pose)
    }

    @Test
    fun contentPresetsAndPhotoGroupsArePreparedOnceAndReplacePlaceholdersByIdentity() {
        val source = requireNotNull(MapMarkerImage.rgba(1, 1, byteArrayOf(90, 20, 0, -1)))
        val catalog = MirLabNativeArt(listOf(source, null))
        assertEquals(1, catalog.loadedPhotos)
        assertSame(catalog.photo(0).image, catalog.photo(4).image)
        assertNotSame(catalog.photo(0).image, catalog.photo(1).image)
        for (layout in MapPhotoLayout.entries) {
            assertSame(catalog.photo(0, layout).image, catalog.photo(3, layout).image)
        }
        for (preset in listOf(MirLabMotionPreset.MORPH, MirLabMotionPreset.CROSSFADE)) {
            val first = catalog.animate(preset, 0f)
            val last = catalog.animate(preset, 1f)
            assertNotSame(first.image, last.image)
            assertEquals(first.pose, last.pose)
            assertSame(catalog.animate(preset, .5f).image, catalog.animate(preset, .5f).image)
        }
    }

    @Test
    fun snapshotConversionPremultipliesSrgbOnce() {
        val bytes = markerRgba(intArrayOf(0x804080ff.toInt(), 0x00ffffff))
        assertEquals(listOf(32, 64, 128, 128, 0, 0, 0, 0), bytes.map { it.toInt() and 255 })
    }
}
