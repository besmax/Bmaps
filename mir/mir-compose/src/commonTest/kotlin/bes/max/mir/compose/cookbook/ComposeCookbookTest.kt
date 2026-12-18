/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.cookbook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import bes.max.mir.*
import bes.max.mir.compose.MirMap
import bes.max.mir.compose.MirSceneCanvas
import bes.max.mir.compose.MirSurfaceMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks selection and projected label order in the standalone Compose recipes. */
class ComposeCookbookTest {
    /** Uses the layer order and projected centers of a scene over a separate raster surface. */
    @Test
    fun surfaceLabelsFollowLayerOrder() {
        val scene = MirScene()
        val layers = stopsAndCursor()
        scene.replaceLayers(layers)
        val labels = scene.frame(mapView).labels()
        assertEquals(listOf("stop", "gps"), labels.map { it.id })
        assertEquals(Offset(150f, 95f), labelOffset(labels.first(), IntSize(20, 10)))
        scene.replaceLayers(layers.reversed())
        assertEquals(listOf("gps", "stop"), scene.frame(mapView).labels().map { it.id })
    }

    /** Selects a custom marker by both layer and object identity. */
    @Test
    fun onlySelectedStopUsesCompose() {
        val scene = MirScene()
        scene.replaceLayers(stopsAndCursor())
        val frame = scene.frame(mapView, selectedId = "stop")
        val stop = frame.items.filterIsInstance<MarkerItem>().single { it.id == "stop" }
        val cursor = frame.items.filterIsInstance<MarkerItem>().single { it.id == "gps" }
        assertTrue(isSelectedStop(stop, "stop"))
        assertFalse(isSelectedStop(cursor, "gps"))
        assertFalse(isSelectedStop(stop, null))
        assertEquals("stop", frame.pick(stop.center))
        assertEquals("gps", frame.pick(cursor.center))
    }
}

private val mapView = SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 400, 200)

private fun stopsAndCursor(): List<LayerNode> {
    val blue = SceneImage(1, 1, byteArrayOf(0, 90, -1, -1))
    val stop = SceneMarker("stop", ScenePoint(-40.0, 0.0), blue, 32.0)
    val cursor = SceneMarker("gps", ScenePoint(40.0, 0.0), blue, 20.0)
    return listOf(MarkerLayer("stops", listOf(stop)), MarkerLayer("navigation", listOf(cursor)))
}

private fun isSelectedStop(marker: MarkerItem, selectedId: String?) =
    marker.layerId == "stops" && marker.id == selectedId

@Composable
private fun StopsMap(modifier: Modifier = Modifier) {
    val layers = remember { stopsAndCursor() }
    var selected by remember { mutableStateOf<String?>(null) }
    MirMap(viewport = mapView, layers = layers, modifier = modifier,
        selectedId = selected, onPick = { selected = it })
}

@Composable
private fun HighlightedStop(modifier: Modifier = Modifier) {
    val scene = remember { MirScene().apply { replaceLayers(stopsAndCursor()) } }
    var selected by remember { mutableStateOf<String?>(null) }
    val frame = remember(scene, selected) { scene.frame(mapView, selectedId = selected) }
    MirSceneCanvas(
        frame = frame,
        modifier = modifier,
        onPick = { selected = it },
        isCustomMarker = { isSelectedStop(it, selected) },
        markerContent = {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Color(0xff114488))
                drawCircle(Color.White, radius = size.minDimension * 0.25f)
            }
        },
    )
}

private fun SceneFrame.labels() = items.filterIsInstance<MarkerItem>().filter { it.opacity > 0.0 }

private fun labelOffset(label: MarkerItem, size: IntSize) =
    Offset(label.center.x.toFloat() - size.width / 2f, label.center.y.toFloat() - size.height / 2f)

@Composable
private fun SurfaceLabels(frame: SceneFrame, rasterSurface: @Composable (Modifier) -> Unit) {
    MirSurfaceMap(
        markers = remember(frame) { frame.labels() },
        markerKey = MarkerItem::id,
        markerOffset = ::labelOffset,
        surface = rasterSurface,
    ) { marker ->
        BasicText(marker.id)
    }
}
