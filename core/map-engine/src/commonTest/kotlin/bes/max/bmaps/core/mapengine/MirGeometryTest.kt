/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MirGeometryTest {
    private val camera = MapCameraSnapshot(
        1, TilePyramid(ZoomRange(0, 0)), MapViewport(scale = 2.0), MapWindow(0.25, 0.25, 0.75, 0.75),
        IntSize(100, 80), fitScale = 1.0, maxScale = 16.0,
    )
    private val frame = MirGraphicsFrame(100, 80, emptyList())
    private val raster = MirGraphicsQuad(
        MirPixels(1, 1, byteArrayOf(0, 0, 0, -1)),
        floatArrayOf(0f, 0f, 100f, 0f, 100f, 80f, 0f, 80f), 1f,
    )

    @Test
    fun themeBackgroundAndMarkerSurviveLargeRefinedRaster() {
        val atlas = List(16) {
            raster.copy(image = MirPixels(512, 512, ByteArray(512 * 512 * 4),
                preview = MirPixels(256, 256, ByteArray(256 * 256 * 4))))
        }
        val pin = MapMarker("pin", MapPoint(.5, .5), "", Color.Green, "", gpu = true)
        val out = frame.copy(draws = atlas).withBackground(Color(0xfff5f8fa))
            .withGeometry(camera, emptyList(), listOf(pin))
        assertEquals(18, out.frame.draws.size)
        val background = out.frame.draws.first()
        assertContentEquals(byteArrayOf(-11, -8, -6, -1), background.image.rgba)
        assertContentEquals(raster.xy, background.xy)
        assertEquals(listOf(pin), out.markers)
    }

    @Test
    fun projectsAndClipsCrossingStrokeOverTheRasterWithPremultipliedColor() {
        val source = frame.copy(draws = listOf(raster))
        val visible = MapPath("crossing", listOf(MapPoint(0.1, 0.375), MapPoint(0.9, 0.375)), Color(0x80402010))
        val hidden = visible.copy(id = "hidden", points = listOf(MapPoint(0.4, 0.9), MapPoint(0.6, 0.9)))
        val draws = source.withGeometry(camera, listOf(hidden, visible), emptyList()).frame.draws
        assertSame(raster, draws.first())
        val stroke = draws.drop(1)
        assertTrue(stroke.isNotEmpty())
        assertClipped(stroke)
        val xs = stroke.flatMap { it.xy.filterIndexed { index, _ -> index % 2 == 0 } }
        assertEquals(0f, xs.min())
        assertEquals(100f, xs.max())
        assertTrue(stroke.any { it.covers(50.2f, 20.4f) })
        val expected = listOf(32f, 16f, 8f, 128f)
        for (quad in stroke) {
            expected.forEachIndexed { index, channel -> assertEquals(channel, quad.effectiveChannel(index), 1f) }
        }
    }

    @Test
    fun clipsConcaveFillAndLeavesItsNotchEmpty() {
        val ring = listOf(
            MapPoint(0.10, 0.35), MapPoint(0.70, 0.35), MapPoint(0.70, 0.45),
            MapPoint(0.45, 0.45), MapPoint(0.45, 0.65), MapPoint(0.10, 0.65),
        )
        val polygon = MapPath("polygon", ring + ring.first(), Color.Red, filled = true)
        for (path in listOf(polygon, polygon.copy(points = polygon.points.reversed()))) {
            val draws = frame.withGeometry(camera, listOf(path), emptyList()).frame.draws
            assertClipped(draws)
            val (fill, stroke) = draws.partition { it.effectiveChannel(3) in 1f..254f }
            assertTrue(fill.isNotEmpty())
            assertTrue(stroke.isNotEmpty())
            assertTrue(draws.indexOf(fill.last()) < draws.indexOf(stroke.first()))
            assertEquals(1, fill.count { it.covers(15.3f, 50.7f) })
            assertEquals(1, fill.count { it.covers(63.2f, 25.9f) })
            assertEquals(0, fill.count { it.covers(63.2f, 50.7f) })
        }
    }

    @Test
    fun drawsOnlyOptedInVisibleCirclePinsWithSharedPixelsAndBothAnchors() {
        val center = marker("center", MapPoint(0.5, 0.5), anchor = MapMarkerAnchor.CENTER)
        val bottom = marker("bottom", MapPoint(0.6, 0.5))
        val hidden = marker("offscreen", MapPoint(0.98, 0.98))
        val compose = marker("compose", MapPoint(0.6, 0.6)).copy(gpu = false)
        val draws = frame.withGeometry(camera, emptyList(), listOf(center, hidden, compose, bottom)).frame.draws
        assertEquals(2, draws.size)
        val (centered, anchored) = draws
        assertSame(centered.image, anchored.image)
        val image = centered.image
        assertTrue(image.width > 1 && image.height > 1)
        assertEquals(0, image.rgba[3].toUByte().toInt())
        val centerAlpha = ((image.height / 2) * image.width + image.width / 2) * 4 + 3
        assertTrue(image.rgba[centerAlpha].toUByte().toInt() > 0)
        assertEquals(50f, (centered.xy[0] + centered.xy[2]) / 2, 0.001f)
        assertEquals(40f, (centered.xy[1] + centered.xy[5]) / 2, 0.001f)
        assertEquals(70f, (anchored.xy[0] + anchored.xy[2]) / 2, 0.001f)
        assertEquals(40f, anchored.xy[5], 0.001f)
    }

    @Test
    fun tintedPinsPremultiplyCoverageAndApplyMarkerAlphaOnce() {
        val opaque = marker("review:selected", MapPoint(.5, .5)).copy(color = Color(0xFF00A878))
        val faded = opaque.copy(id = "faded", color = Color(0x8000A878))
        val red = opaque.copy(id = "red", color = Color.Red)
        val draws = frame.withGeometry(camera, emptyList(), listOf(opaque, faded, red)).frame.draws
        assertSame(draws[0].image, draws[1].image)
        assertSame(draws[0].image, frame.withGeometry(camera, emptyList(), listOf(opaque)).frame.draws.single().image)
        assertTrue(draws[0].image !== draws[2].image)
        assertEquals(1f, draws[0].opacity)
        assertEquals(128f / 255, draws[1].opacity)
        val rgba = draws[1].image.rgba
        val center = (8 * 16 + 8) * 4
        assertEquals(listOf(0, 168, 120, 255), (0..3).map { rgba[center + it].toUByte().toInt() })
        val edge = 7 * 4
        val coverage = rgba[edge + 3].toUByte().toInt()
        assertTrue(coverage in 1..254)
        assertEquals(0, rgba[edge].toInt())
        assertEquals((168 * coverage + 127) / 255, rgba[edge + 1].toUByte().toInt())
        assertEquals((120 * coverage + 127) / 255, rgba[edge + 2].toUByte().toInt())
        assertTrue(rgba.take(4).all { it == 0.toByte() })
    }

    @Test
    fun pinColorsShareFrameLimitsWithRasterAndPaths() {
        val pins = List(17) { marker("pin-$it", MapPoint(.5, .5)).copy(color = Color(0xff000000L + it)) }
        val path = horizontalPath("path", Color.Blue)
        val overlays = frame.withGeometry(camera, listOf(path), pins)
        assertEquals(pins.drop(1), overlays.markers)
        assertEquals(16, overlays.frame.draws.map { it.image }.distinct().size)
        assertTrue(overlays.paths.isEmpty())

        val almostFull = MirPixels(256, 8191, ByteArray(256 * 8191 * 4))
        val slotLimited = List(63) { raster.copy(image = MirPixels(1, 1, ByteArray(4))) }
        for (rasterDraws in listOf(listOf(raster.copy(image = almostFull)), slotLimited)) {
            val limited = frame.copy(draws = rasterDraws).withGeometry(camera, listOf(path), pins)
            assertEquals(listOf(pins.last()), limited.markers)
            assertEquals(rasterDraws.size + 1, limited.frame.draws.size)
        }
    }

    @Test
    fun drawsPathsAndMarkersInZOrderAboveTheRaster() {
        val source = frame.copy(draws = listOf(raster))
        val top = horizontalPath("top", Color.Red).copy(zIndex = 5f)
        val back = horizontalPath("back", Color.Blue).copy(zIndex = -1f)
        val middle = marker("middle", MapPoint(0.5, 0.5)).copy(zIndex = 2f)
        val draws = source.withGeometry(camera, listOf(top, back), listOf(middle)).frame.draws
        assertSame(raster, draws.first())
        assertEquals(255f, draws[1].effectiveChannel(2), 1f)
        val markerIndex = draws.indexOfFirst { it.image.width > 1 }
        assertTrue(markerIndex > 1 && markerIndex < draws.lastIndex)
        assertEquals(255f, draws.last().effectiveChannel(0), 1f)
    }

    @Test
    fun boundsOverlayTextureUseAndReusesAnAdmittedColor() {
        val paths = List(17) { index ->
            horizontalPath("color-$index", Color(0xFF000000L or ((index + 1).toLong() shl 16)))
        }
        val repeat = paths.first().copy(id = "repeat", points = listOf(MapPoint(0.35, 0.65), MapPoint(0.65, 0.65)))
        val draws = frame.withGeometry(camera, paths + repeat, emptyList()).frame.draws
        val images = draws.map { it.image }.distinct()
        assertEquals(16, images.size)
        assertTrue(images.sumOf { it.rgba.size } <= 2 * 1024 * 1024)
        assertSame(draws.first().image, draws.last().image)
        assertTrue(draws.any { it.image === draws.first().image && it.covers(50.2f, 64.4f) })
    }

    @Test
    fun tenThousandSharedIconsKeepRasterOrderAndPickOnlyAdmittedOccurrences() {
        val art = MapMarkerArtwork(MapMarkerImage(raster.image), sizePx = 8f)
        val pin = marker("icon", MapPoint(.5, .5), MapMarkerAnchor.CENTER).copy(artwork = art)
        val icons = List(10_000) { index ->
            when (index) {
                0, 9_999 -> pin
                else -> pin.copy(id = "icon-$index", position = MapPoint(.25 + index % 100 / 200.0, .5))
            }
        }
        val result = frame.copy(draws = listOf(raster)).withGeometry(camera, emptyList(), icons)
        assertEquals(10_000, result.frame.draws.size)
        assertSame(raster, result.frame.draws.first())
        assertEquals(9_999, result.markers.size)
        for (i in 1 until icons.size) {
            assertSame(icons[i], result.markers[i - 1])
            assertSame(art.image.pixels, result.frame.draws[i].image)
        }
        assertEquals(-3f, result.frame.draws[1].xy.first())
        assertEquals(46f, result.frame.draws.last().xy.first())
        assertSame(pin, mirHitMarker(camera, result.markers, emptyMap(), Offset(50f, 40f)))
    }

    @Test
    fun sharedIconsRespectClippingPoseAndStablePriorityWithOrWithoutSortedInput() {
        val art = MapMarkerArtwork(MapMarkerImage(raster.image), sizePx = 8f)
        val pin = marker("edge", MapPoint(.24, .5), MapMarkerAnchor.CENTER).copy(artwork = art)
        val behind = pin.copy(id = "behind", zIndex = -1f)
        val shifted = pin.copy(id = "shifted", artwork = art.copy(pose = MapMarkerPose(offsetX = 2f, opacity = .5f)))
        val outside = pin.copy(id = "outside", position = MapPoint(.2, .5))
        val compose = pin.copy(id = "compose", gpu = false)
        val invalid = pin.copy(id = "invalid", zIndex = Float.NaN)
        val source = frame.copy(draws = List(9_998) { raster })
        for (order in listOf(listOf(behind, pin, compose, shifted), listOf(pin, compose, shifted, behind))) {
            val result = source.withGeometry(camera, emptyList(), order + outside + invalid)
            assertEquals(listOf(pin, compose, shifted), result.markers)
            assertEquals(-6f, result.frame.draws[9_998].xy.first())
            assertEquals(-4f, result.frame.draws.last().xy.first())
            assertEquals(.5f, result.frame.draws.last().opacity)
            assertSame(shifted, mirHitMarker(camera, result.markers, emptyMap(), Offset(1f, 40f)))
        }
    }

    @Test
    fun leavesRoomForRasterAndBoundsTotalQuads() {
        val source = frame.copy(draws = List(9_999) { raster })
        val pins = List(3) { marker("pin-$it", MapPoint(0.5, 0.5)) }
        val draws = source.withGeometry(camera, emptyList(), pins).frame.draws
        assertEquals(10_000, draws.size)
        assertTrue(draws.take(9_999).all { it === raster })
        assertTrue(draws.last().image.width > 1)
    }

    @Test
    fun fittedReviewTrackKeepsItsLastSegmentAndSelectedPin() {
        val points = List(6_001) { i -> MapPoint(0.3 + i * 0.4 / 6000, 0.5 + (i % 2) * 0.0001) }
        val track = MapPath("review:track", points, Color.Red)
        val pin = marker("review:selected", points.last(), MapMarkerAnchor.CENTER).copy(zIndex = 10f)
        val overlays = frame.withGeometry(camera, listOf(track), listOf(pin))
        val draws = overlays.frame.draws
        assertTrue(draws.size < 1000)
        assertTrue(draws.dropLast(1).any { it.covers(89.98f, 40.1f) })
        assertTrue(draws.last().image.width > 1)
        assertEquals(pin, mirHitMarker(camera, overlays.markers, emptyMap(), Offset(90f, 40f)))
        assertEquals(track, mirHitPath(overlays, Offset(89f, 40f), 3f))
    }

    @Test
    fun budgetReservesTheVisiblePinAndPicksOnlyTheEmittedPartOfThePath() {
        val source = frame.copy(draws = List(9_998) { raster })
        val path = MapPath("turn", listOf(MapPoint(.3, .4), MapPoint(.5, .4), MapPoint(.5, .65)), Color.Red)
        val pin = marker("selected", MapPoint(.5, .65)).copy(zIndex = 10f)
        val other = pin.copy(id = "lower", zIndex = 1f, position = MapPoint(.6, .6))
        val hidden = pin.copy(id = "transparent", color = Color.Transparent)
        val overlays = source.withGeometry(camera, listOf(path), listOf(hidden, pin))
        assertEquals(10_000, overlays.frame.draws.size)
        assertEquals(listOf(pin), overlays.markers)
        assertEquals(path, mirHitPath(overlays, Offset(25f, 24f), 3f))
        assertNull(mirHitPath(overlays, Offset(50f, 55f), 3f))
        val single = source.copy(draws = source.draws + raster).withGeometry(camera, listOf(path), listOf(other, pin))
        assertEquals(listOf(pin), single.markers)
        assertNull(mirHitMarker(camera, single.markers, emptyMap(), Offset(70f, 50f)))
        assertNull(mirHitPath(single, Offset(25f, 24f), 3f))
    }

    @Test
    fun preservesRasterForInvalidProjectionAndSkipsNonFiniteGeometry() {
        val source = frame.copy(draws = listOf(raster))
        val invalidWindow = camera.copy(visibleWindow = MapWindow(0.25, 0.25, 0.25, 0.75))
        val path = horizontalPath("valid", Color.Red)
        assertEquals(source.draws, source.withGeometry(invalidWindow, listOf(path), emptyList()).frame.draws)

        val invalidPath = path.copy(points = listOf(MapPoint(0.3, 0.4), MapPoint(Double.NaN, 0.4), MapPoint(0.7, 0.4)))
        val invalidPin = marker("invalid", MapPoint(0.5, Double.POSITIVE_INFINITY))
        assertEquals(source.draws, source.withGeometry(camera, listOf(invalidPath), listOf(invalidPin)).frame.draws)
    }

    private fun horizontalPath(id: String, color: Color) =
        MapPath(id, listOf(MapPoint(0.35, 0.5), MapPoint(0.65, 0.5)), color)

    private fun marker(id: String, point: MapPoint, anchor: MapMarkerAnchor = MapMarkerAnchor.BOTTOM_CENTER) =
        MapMarker(id, point, icon = "", color = Color.White, label = "", anchor = anchor, gpu = true)

    private fun assertClipped(draws: List<MirGraphicsQuad>) {
        for (quad in draws) {
            assertEquals(8, quad.xy.size)
            for (index in quad.xy.indices step 2) {
                assertTrue(quad.xy[index] in 0f..100f)
                assertTrue(quad.xy[index + 1] in 0f..80f)
            }
        }
    }

    private fun MirGraphicsQuad.effectiveChannel(index: Int) = image.rgba[index].toUByte().toInt() * opacity

    private fun MirGraphicsQuad.covers(x: Float, y: Float): Boolean =
        triangleCovers(x, y, 0, 1, 2) || triangleCovers(x, y, 0, 2, 3)

    private fun MirGraphicsQuad.triangleCovers(x: Float, y: Float, a: Int, b: Int, c: Int): Boolean {
        fun cross(i: Int, j: Int, px: Float, py: Float): Float =
            (xy[j * 2] - xy[i * 2]) * (py - xy[i * 2 + 1]) - (xy[j * 2 + 1] - xy[i * 2 + 1]) * (px - xy[i * 2])
        if (cross(a, b, xy[c * 2], xy[c * 2 + 1]) == 0f) return false
        val sides = listOf(cross(a, b, x, y), cross(b, c, x, y), cross(c, a, x, y))
        return sides.all { it >= 0f } || sides.all { it <= 0f }
    }
}
