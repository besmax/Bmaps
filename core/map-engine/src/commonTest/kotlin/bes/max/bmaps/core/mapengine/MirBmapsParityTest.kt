/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.integration.drawableLayers
import bes.max.bmaps.core.mapengine.integration.seekDestination

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.cameraDestination
import bes.max.bmaps.core.mapengine.camera.coverageWindow
import bes.max.bmaps.core.mapengine.camera.mapPosition
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapMarkerLayer
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.render.withGeometry
import bes.max.bmaps.core.mapengine.tiles.localViewport
import bes.max.bmaps.core.mapengine.tiles.worldViewport


import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MirBmapsParityTest {
    @Test
    fun bothAdaptersPreserveViewportSelectionAndLayerOrder() {
        val pyramid = TilePyramid(ZoomRange(2, 5), 1, 1, 2, 1)
        val config = MapConfig(pyramid, maxScale = 8.0)
        val viewport = MapViewport(MapPoint(.375, .5), 4.0)
        val layout = IntSize(1024, 512)
        val legacy = referenceCamera(1, 12, config, layout, viewport.center, 1.0, .25, 2.0)
        val mir = mirCamera(1, 12, config, layout, viewport)
        val objects = MapMarkerLayer()
        val pin = MapMarker("saved", viewport.center, "", Color.Green, "", MapMarkerAnchor.CENTER, gpu = true)
        objects.apply(listOf(pin, pin.copy(id = "gps", gpu = false, zIndex = 5f)))
        val source = TileSourceFactory { error("Filtering must not open sources") }
        val stack = listOf(TileLayer("base", source), TileLayer("invisible", source, visible = false),
            TileLayer("muted", source, 0f), TileLayer("relief", source, .45f))
        for ((camera, native) in listOf(legacy to false, mir to true)) {
            assertEquals(viewport, camera.viewport)
            assertEquals(MapWindow(.25, .375, .5, .625), camera.visibleWindow)
            assertEquals(listOf("saved", "gps"), objects.query(camera, MapMarkerMode.Hybrid, native).markers.map { it.id })
            assertEquals(listOf("base" to 1f, "relief" to .45f), stack.drawableLayers().map { it.id to it.opacity })
            assertEquals(8.0, seekDestination(camera, 1, viewport.copy(scale = 16.0))?.scale)
            assertNull(seekDestination(camera, 2, viewport))
        }
    }

    @Test
    fun rotatedScreenAndInverseAgreeAtTheDateLineAndNativePinsStayUpright() {
        val pyramid = TilePyramid(ZoomRange(2, 4), 3, 1)
        val viewport = MapViewport(MapPoint(.5, .5), 2.0, 90.0)
        val camera = mirCamera(2, 8, MapConfig(pyramid), IntSize(800, 400), viewport)
        val point = MapPoint(.5, .125)
        val anchor = camera.screenPosition(point)
        assertEquals(700f, anchor.x, .001f)
        assertEquals(200f, anchor.y, .001f)
        assertEquals(point.x, camera.mapPosition(anchor)!!.x, 1e-8)
        assertEquals(point.y, camera.mapPosition(anchor)!!.y, 1e-8)
        assertEquals(viewport, pyramid.localViewport(pyramid.worldViewport(viewport)))
        assertEquals(0.0, camera.coverageWindow.top, 1e-8)
        val pin = MapMarker("pin", point, "", Color.Green, "", MapMarkerAnchor.CENTER, gpu = true)
        val layer = MapMarkerLayer()
        layer.apply(listOf(pin))
        assertEquals(pin, layer.query(camera, MapMarkerMode.Native, true).markers.single())
        val quad = MirGraphicsFrame(800, 400, emptyList()).withGeometry(camera, emptyList(), listOf(pin)).frame.draws.single()
        assertEquals(700f, (quad.xy[0] + quad.xy[4]) / 2, .001f)
        assertEquals(quad.xy[1], quad.xy[3])
        assertNull(cameraDestination(camera, viewport.copy(rotation = Double.NaN)))
    }
}

// Frozen camera oracle for historical viewport comparisons.
private fun referenceCamera(
    session: Long, generation: Int, config: MapConfig, size: IntSize, center: MapPoint,
    scale: Double, fit: Double, maximum: Double,
): MapCameraSnapshot {
    val (width, height) = requireNotNull(config.pyramid.engineSize())
    val dx = size.width / (2.0 * width * scale)
    val dy = size.height / (2.0 * height * scale)
    return MapCameraSnapshot(
        session, config.pyramid, MapViewport(center, scale / fit),
        MapWindow(center.x - dx, center.y - dy, center.x + dx, center.y + dy),
        size, fit, maximum / fit, config.minScale, config.interactions.zoom, generation,
    )
}
