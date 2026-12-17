/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine


import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MirBmapsParityTest {
    @Test
    fun bothAdaptersPreserveViewportSelectionAndLayerOrder() {
        val pyramid = TilePyramid(ZoomRange(2, 5), 1, 1, 2, 1)
        val config = RasterMapConfig(pyramid, maxScale = 8.0)
        val viewport = MapViewport(MapPoint(.375, .5), 4.0)
        val layout = IntSize(1024, 512)
        val legacy = referenceCamera(1, 12, config, layout, viewport.center, 1.0, .25, 2.0)
        val mir = mirCamera(1, 12, config, layout, viewport)
        val objects = MapMarkerLayer()
        val pin = MapMarker("saved", viewport.center, "", Color.Green, "", MapMarkerAnchor.CENTER, gpu = true)
        objects.apply(listOf(pin, pin.copy(id = "gps", gpu = false, zIndex = 5f)))
        val source = TileSourceFactory { error("Filtering must not open sources") }
        val stack = listOf(RasterLayer("base", source), RasterLayer("invisible", source, visible = false),
            RasterLayer("muted", source, 0f), RasterLayer("relief", source, .45f))
        for ((camera, native) in listOf(legacy to false, mir to true)) {
            assertEquals(viewport, camera.viewport)
            assertEquals(MapWindow(.25, .375, .5, .625), camera.visibleWindow)
            assertEquals(listOf("saved", "gps"), objects.query(camera, MapMarkerMode.Hybrid, native).markers.map { it.id })
            assertEquals(listOf("base" to 1f, "relief" to .45f), stack.drawableLayers().map { it.id to it.opacity })
            assertEquals(8.0, seekDestination(camera, 1, viewport.copy(scale = 16.0))?.scale)
            assertNull(seekDestination(camera, 2, viewport))
        }
    }
}
