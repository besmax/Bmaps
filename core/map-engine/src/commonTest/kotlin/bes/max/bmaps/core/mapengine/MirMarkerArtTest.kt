/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapMarkerArtwork
import bes.max.bmaps.core.mapengine.overlay.MapMarkerIcon
import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.MapMarkerPose
import bes.max.bmaps.core.mapengine.overlay.MapPhotoLayout
import bes.max.bmaps.core.mapengine.overlay.MapPhotoShape
import bes.max.bmaps.core.mapengine.overlay.artworkOverscanPx
import bes.max.bmaps.core.mapengine.overlay.artworkVisible
import bes.max.bmaps.core.mapengine.overlay.decodeMarkerImage
import bes.max.bmaps.core.mapengine.overlay.hitArtwork
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.render.withGeometry
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MirMarkerArtTest {
    private val camera = MapCameraSnapshot(
        1, TilePyramid(ZoomRange(0, 0)), MapViewport(), MapWindow(0.0, 0.0, 1.0, 1.0),
        IntSize(160, 160), fitScale = 1.0, maxScale = 8.0,
    )
    private val frame = MirGraphicsFrame(160, 160, emptyList())
    private val anchor = Offset(80f, 80f)
    private val marker = MapMarker("a", MapPoint(.5, .5), "", Color.White, "", MapMarkerAnchor.CENTER, gpu = true)
    private val red = requireNotNull(MapMarkerImage.rgba(1, 1, byteArrayOf(-1, 0, 0, -1)))
    private val blue = requireNotNull(MapMarkerImage.rgba(1, 1, byteArrayOf(0, 0, -1, -1)))

    @Test
    fun rejectsInvalidOrUnboundedInputBeforeDecodingAndCopiesAcceptedRgba() {
        var calls = 0
        fun decode(bytes: ByteArray): MirPixels {
            calls++
            return MirPixels(1, 1, bytes)
        }
        assertNull(decodeMarkerImage(byteArrayOf(), ::decode))
        assertNull(decodeMarkerImage(ByteArray(4 * 1024 * 1024 + 1), ::decode))
        assertEquals(0, calls)
        assertNull(decodeMarkerImage(byteArrayOf(1), ::decode))
        assertNull(MapMarkerImage.rgba(Int.MAX_VALUE, Int.MAX_VALUE, byteArrayOf()))
        assertNull(MapMarkerImage.rgba(1, 1, byteArrayOf(-1, 0, 0, 100)))
        val source = byteArrayOf(90, 40, 0, 100)
        val image = requireNotNull(MapMarkerImage.rgba(1, 1, source))
        source.fill(0)
        assertEquals(90, image.channel(0, 0, 0))
        assertEquals(100, image.channel(0, 0, 3))
    }

    @Test
    fun rotatedBottomAnchorAndHitUseTheSamePoseAndTextureAcrossFrames() {
        val pose = MapMarkerPose(scale = 2f, opacity = .5f, rotationDegrees = 90f, offsetX = 4f, offsetY = -8f)
        val art = MapMarkerArtwork(red, 20f, pose)
        val pin = marker.copy(anchor = MapMarkerAnchor.BOTTOM_CENTER, artwork = art)
        val quad = frame.withGeometry(camera, emptyList(), listOf(pin)).frame.draws.single()
        assertEquals(.5f, quad.opacity)
        assertEquals(124f, quad.xy[0], .001f)
        assertEquals(52f, quad.xy[1], .001f)
        assertEquals(84f, (quad.xy[4] + quad.xy[6]) / 2f, .001f)
        assertEquals(72f, (quad.xy[5] + quad.xy[7]) / 2f, .001f)
        assertTrue(pin.hitArtwork(anchor, Offset(120f, 72f)))
        assertFalse(pin.hitArtwork(anchor, Offset(80f, 72f)))
        val moved = pin.copy(artwork = art.copy(pose = MapMarkerPose(offsetX = 8f)))
        assertSame(quad.image, frame.withGeometry(camera, emptyList(), listOf(moved)).frame.draws.single().image)
        val replaced = pin.copy(artwork = art.copy(image = blue))
        assertNotSame(quad.image, frame.withGeometry(camera, emptyList(), listOf(replaced)).frame.draws.single().image)
    }

    @Test
    fun invalidInvisibleAndOffscreenArtDoesNotConsumeSlotsOrRemainPickable() {
        val poses = listOf(MapMarkerPose(scale = 0f), MapMarkerPose(offsetX = Float.NaN),
            MapMarkerPose(rotationDegrees = Float.POSITIVE_INFINITY), MapMarkerPose(opacity = .001f),
            MapMarkerPose(offsetX = -200f))
        val markers = poses.mapIndexed { i, pose -> marker.copy(id = "$i", artwork = MapMarkerArtwork(red, 20f, pose)) }
        val result = frame.withGeometry(camera, emptyList(), markers)
        assertTrue(result.markers.isEmpty())
        assertTrue(result.frame.draws.isEmpty())
        assertTrue(markers.none { it.hitArtwork(anchor, anchor) })
    }

    @Test
    fun texturePressurePreservesSharedArtAndHighestPriorityMarkers() {
        val unique = List(17) { index ->
            marker.copy(id = "$index", zIndex = index.toFloat(), artwork = MapMarkerArtwork(
                requireNotNull(MapMarkerImage.rgba(1, 1, byteArrayOf(index.toByte(), 0, 0, -1))),
            ))
        }
        val repeated = unique.last().copy(id = "same")
        val out = frame.withGeometry(camera, emptyList(), unique + repeated)
        assertEquals(unique.drop(1) + repeated, out.markers)
        assertEquals(16, out.frame.draws.map { it.image }.distinct().size)
        val slots = MirSlotCache()
        var uploads = 0
        repeat(2) { assertTrue(slots.render(out.frame, { _, _ -> uploads++; true }, { true })) }
        assertEquals(16, uploads)
    }

    @Test
    fun centeredCropAndFitPreservePremultipliedTransparency() {
        val strip = requireNotNull(MapMarkerImage.rgba(3, 1, byteArrayOf(-1, 0, 0, -1, 0, 110, 0, 110, 0, 0, -1, -1)))
        val cropped = MapMarkerImage.photo(strip, MapPhotoShape.SQUARE, borderPx = 0f, shadow = false)
        val middle = cropped.width / 2
        assertTrue(cropped.channel(middle, middle, 1) in 109..110)
        assertTrue(cropped.channel(middle, middle, 3) in 110..112)
        val fit = MapMarkerImage.photo(strip, MapPhotoShape.SQUARE, borderPx = 0f, shadow = false, fit = true)
        assertEquals(0, fit.channel(middle, 16, 3))
        assertTrue(fit.channel(12, middle, 0) > 240)
        assertTrue(fit.channel(fit.width - 12, middle, 2) > 240)
        assertPremultiplied(cropped)
        assertPremultiplied(fit)
    }

    @Test
    fun fractionalRimOverOpaqueImageHasNoTransparentSeam() {
        val image = MapMarkerImage.photo(red, MapPhotoShape.SQUARE, borderPx = 3.5f, shadow = false)
        val middle = image.height / 2
        assertEquals(255, image.channel(11, middle, 3))
        assertTrue(image.channel(11, middle, 1) in 125..130)
        val transparent = MapMarkerImage.icon(MapMarkerIcon.PIN, Color.Transparent)
        assertTrue(transparent.pixels.rgba.all { it == 0.toByte() })
    }

    @Test
    fun masksExcludeShadowAndClippedCornersButIncludePointerAndPlaceholder() {
        fun pin(shape: MapPhotoShape) = marker.copy(artwork = MapMarkerArtwork(MapMarkerImage.photo(null, shape), 100f))
        assertTrue(pin(MapPhotoShape.SQUARE).hitArtwork(anchor, Offset(40f, 40f)))
        assertFalse(pin(MapPhotoShape.CIRCLE).hitArtwork(anchor, Offset(40f, 40f)))
        assertFalse(pin(MapPhotoShape.ROUNDED).hitArtwork(anchor, Offset(39f, 39f)))
        assertTrue(pin(MapPhotoShape.PIN).hitArtwork(anchor, Offset(80f, 125f)))
        assertFalse(pin(MapPhotoShape.PIN).hitArtwork(anchor, Offset(91f, 125f)))
        assertTrue(MapPhotoShape.entries.all { pin(it).hitArtwork(anchor, anchor) })
        val circle = MapMarkerImage.photo(red)
        assertTrue(circle.pixels.rgba.indices.any { it % 4 == 3 && (circle.pixels.rgba[it].toInt() and 255) in 1..254 })
    }

    @Test
    fun iconsAndGroupsAreDistinctBoundedReusableDrawsWithBadges() {
        val items = listOf(red, blue, null, red)
        val groups = MapPhotoLayout.entries.map { MapMarkerImage.group(items, it, count = 27) }
        assertEquals(3, groups.map { it.pixels.rgba.contentHashCode() }.distinct().size)
        val small = MapMarkerImage.group(items, MapPhotoLayout.GRID, count = 3)
        assertFalse(groups.last().pixels.rgba.contentEquals(small.pixels.rgba))
        val icons = MapMarkerIcon.entries.map { MapMarkerImage.icon(it, Color(0xff00a878)) }
        assertEquals(icons.size, icons.map { it.pixels.rgba.contentHashCode() }.distinct().size)
        for (image in groups + icons) {
            assertTrue(image.pixels.rgba.size <= 192 * 192 * 4)
            assertPremultiplied(image)
            assertTrue(image.pixels.rgba.any { it == (-1).toByte() })
        }
    }

    @Test
    fun nativeCullingIncludesShiftedArtAndExcludesOffscreenBounds() {
        val moved = marker.copy(artwork = MapMarkerArtwork(red, 80f, MapMarkerPose(offsetX = 12f)))
        assertTrue(moved.artworkOverscanPx >= 52)
        assertTrue(moved.artworkVisible(Offset(-50f, 60f), 160, 160))
        assertFalse(moved.artworkVisible(Offset(-53f, 60f), 160, 160))
    }

    @Test
    fun blendingKeepsEndpointsAndInterpolatesPremultipliedComponents() {
        val translucent = requireNotNull(MapMarkerImage.rgba(1, 1, byteArrayOf(0, 0, 80, 80)))
        assertSame(red, red.blend(translucent, 0f))
        assertSame(translucent, red.blend(translucent, 1f))
        val half = red.blend(translucent, .5f)
        assertEquals(128, half.channel(0, 0, 0))
        assertEquals(40, half.channel(0, 0, 2))
        assertEquals(168, half.channel(0, 0, 3))
    }

    private fun MapMarkerImage.channel(x: Int, y: Int, c: Int) = pixels.rgba[(y * width + x) * 4 + c].toInt() and 255

    private fun assertPremultiplied(image: MapMarkerImage) {
        val rgba = image.pixels.rgba
        for (i in rgba.indices step 4) {
            val a = rgba[i + 3].toInt() and 255
            for (c in 0..2) assertTrue((rgba[i + c].toInt() and 255) <= a)
        }
    }
}
