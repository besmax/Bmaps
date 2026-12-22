/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.overlay.CURRENT_LOCATION_MARKER
import bes.max.bmaps.core.mapengine.overlay.CurrentLocationOverlays
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapNavigationMarker
import bes.max.bmaps.core.mapengine.overlay.artworkQuad
import bes.max.bmaps.core.mapengine.overlay.currentLocationOverlays
import bes.max.bmaps.core.mapengine.overlay.withNavigationArtwork
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CurrentLocationOverlayTest {
    private val pyramid = TilePyramid(ZoomRange(0, 3))
    private val position = GeographicCoordinate(0.0, 0.0)

    @Test
    fun nativePositionReusesArtworkAndKeepsTheSameClippedAccuracyGeometry() {
        val dateline = GeographicCoordinate(0.0, 179.9)
        val compose = currentLocationOverlays(dateline, 25_000.0, pyramid, "Position")
        val native = currentLocationOverlays(dateline, 25_000.0, pyramid, "Position", native = true, density = 2f)
        val legacyMarker = compose.markers.single()
        val marker = native.markers.single()
        val artwork = assertNotNull(marker.artwork)

        assertFalse(legacyMarker.gpu)
        assertNull(legacyMarker.artwork)
        assertEquals(legacyMarker, marker.copy(gpu = false, artwork = null))
        assertTrue(marker.gpu)
        assertEquals(48f, artwork.sizePx)
        assertTrue(artwork.image.hit(artwork.image.width / 2, artwork.image.height / 2))
        assertFalse(artwork.image.hit(0, 0))
        assertSame(artwork.image, location(native = true).artwork?.image)
        assertEquals(compose.paths, native.paths)
        val accuracy = native.paths.single()
        assertFalse(accuracy.clickable)
        assertTrue(accuracy.points.all { it.isValid })
        assertTrue(accuracy.points.any { it.x == 1.0 })
    }

    @Test
    fun courseChangesRotateOneSharedCenteredNavigatorTexture() {
        val north = location(native = true, navigator = true, course = 0f)
        val east = location(native = true, navigator = true, course = 450f)
        val west = location(native = true, navigator = true, course = -90f)
        val artwork = assertNotNull(north.artwork)

        assertEquals(MapMarkerAnchor.CENTER, north.anchor)
        assertEquals(north.position, east.position)
        assertEquals(CURRENT_LOCATION_MARKER, east.id)
        assertEquals(32f, artwork.sizePx)
        assertEquals(0f, artwork.pose.rotationDegrees)
        assertEquals(90f, east.artwork?.pose?.rotationDegrees)
        assertEquals(270f, west.artwork?.pose?.rotationDegrees)
        assertSame(artwork.image, east.artwork?.image)
        assertSame(artwork.image, west.artwork?.image)
        val quad = assertNotNull(east.artworkQuad(50f, 60f, 100.0, 120.0))
        assertEquals(50f, quad.xy.filterIndexed { index, _ -> index % 2 == 0 }.average().toFloat())
        assertEquals(60f, quad.xy.filterIndexed { index, _ -> index % 2 == 1 }.average().toFloat())
    }

    @Test
    fun missingCourseUsesThePositionDotAndMissingFixProducesNoOverlay() {
        val dot = assertNotNull(location(native = true, course = 90f).artwork)
        val unknown = assertNotNull(location(native = true, navigator = true).artwork)
        val invalid = assertNotNull(location(native = true, navigator = true, course = Float.NaN).artwork)
        val compose = location(native = false, navigator = true, course = 90f)

        assertEquals(0f, dot.pose.rotationDegrees)
        assertSame(dot.image, unknown.image)
        assertSame(dot.image, invalid.image)
        assertFalse(compose.gpu)
        assertNull(compose.artwork)
        assertEquals(CurrentLocationOverlays(), currentLocationOverlays(
            null, 25.0, pyramid, "Position", native = true, navigator = true, courseDegrees = 90f,
        ))
    }

    @Test
    fun navigationEndpointsUseDistinctReusableArtworkOnlyWhenOptedIn() {
        val marker = MapMarker("start", MapPoint(0.25, 0.75), "place", Color(0xFFFFB300), "Start",
            anchor = MapMarkerAnchor.CENTER, zIndex = 12f)
        val start = marker.withNavigationArtwork(MapNavigationMarker.START, native = true, courseDegrees = 30f, density = 2f)
        val turned = marker.withNavigationArtwork(MapNavigationMarker.START, native = true, courseDegrees = 100f)
        val finishMarker = marker.copy(id = "finish", position = MapPoint(0.75, 0.25), label = "Finish")
        val finish = finishMarker.withNavigationArtwork(MapNavigationMarker.FINISH, native = true, courseDegrees = 30f)

        assertSame(marker, marker.withNavigationArtwork(MapNavigationMarker.START, native = false, courseDegrees = 30f))
        assertTrue(start.gpu && finish.gpu)
        assertEquals(marker, start.copy(gpu = false, artwork = null))
        assertEquals(finishMarker, finish.copy(gpu = false, artwork = null))
        assertEquals(88f, start.artwork?.sizePx)
        assertEquals(30f, start.artwork?.pose?.rotationDegrees)
        assertEquals(100f, turned.artwork?.pose?.rotationDegrees)
        assertEquals(0f, finish.artwork?.pose?.rotationDegrees)
        assertSame(start.artwork?.image, turned.artwork?.image)
        assertNotSame(start.artwork?.image, finish.artwork?.image)
    }

    private fun location(native: Boolean, navigator: Boolean = false, course: Float? = null): MapMarker =
        currentLocationOverlays(position, null, pyramid, "Position", native = native, navigator = navigator,
            courseDegrees = course).markers.single()
}
