/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import bes.max.mir.*
import kotlin.test.*

class MirSceneCanvasTest {
    private val content: @Composable (MarkerItem) -> Unit = {}
    private val image = SceneImage(2, 1, byteArrayOf(-1, 0, 0, -128, 0, -1, 0, 0))
    private val viewport = SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 800, 600)

    @Test
    fun mapKeepsCustomMarkerBetweenCanvasRunsAndPicksTheTopItem() {
        val frame = mapFrame(image, viewport)
        val runs = sceneRuns(frame.items, null) { MarkerSlots(isCustomMarker = { it.id == "pin" }, markerContent = content) }
        assertEquals(3, runs.size)
        assertEquals(CanvasRun(0, 1), runs.first())
        assertEquals("pin", assertIs<CustomMarker>(runs[1]).item.id)
        assertEquals(CanvasRun(2, 3), runs.last())
        assertEquals(listOf(CanvasRun(0, 3)), sceneRuns(frame.items, null) { MarkerSlots() })
        assertEquals("trail", frame.pick(ScenePoint(400.0, 300.0)))
        assertEquals("pin", frame.pick(ScenePoint(392.0, 305.0)))
        assertNull(frame.pick(ScenePoint(0.0, 0.0)))
    }

    @Test
    fun imageViewerPreservesPixelAspectAndRotationAtNonGeographicCoordinates() {
        val frame = imageFrame(image)
        val item = assertIs<MarkerItem>(frame.items.single())
        assertEquals(ScenePoint(400.0, 300.0), item.center)
        assertEquals(32f, markerSize(item.sizePx, item.image).width)
        assertEquals(16f, markerSize(item.sizePx, item.image).height)
        assertEquals("inspection", frame.pick(ScenePoint(400.0, 292.0)))
        assertNull(frame.pick(ScenePoint(400.0, 308.0)))
        val slots = MarkerSlots(mode = MarkerMode.Compose, markerContent = content)
        assertEquals(item, assertIs<CustomMarker>(sceneRuns(frame.items, null) { slots }.single()).item)
        assertTrue(sceneImages(frame.items, sceneRuns(frame.items, null) { slots }).isEmpty())
    }

    @Test
    fun crossfadeOnlyPreparesVisibleBitmapOwners() {
        val previous = SceneImage(1, 1, byteArrayOf(0, 0, 0, -1))
        val anchor = assertIs<MarkerItem>(imageFrame(image).items.single())
        val blended = anchor.copy(previousImage = previous, imageMix = .5)
        val native = MarkerSlots()
        fun prepared(item: MarkerItem): Set<SceneImage> {
            val items = listOf(item)
            return sceneImages(items, sceneRuns(items, null) { native })
        }
        assertEquals(setOf(previous, image), prepared(blended))
        assertEquals(setOf(previous), prepared(blended.copy(imageMix = 0.0)))
        assertEquals(setOf(image), prepared(blended.copy(imageMix = 1.0)))
        assertTrue(prepared(blended.copy(opacity = 0.0)).isEmpty())
        val hidden = listOf(blended.copy(sizePx = 0.0))
        val custom = MarkerSlots(mode = MarkerMode.Compose, callout = content, markerContent = content)
        assertEquals(listOf(CanvasRun(0, 1)), sceneRuns(hidden, anchor.id) { custom })
    }

    @Test
    fun straightRgbaIsNotPremultipliedTwice() {
        assertContentEquals(intArrayOf(0x80ff0000.toInt(), 0x0000ff00), image.copyRgba().toArgbPixels())
    }
}

private fun mapFrame(image: SceneImage, viewport: SceneViewport): SceneFrame {
    val scene = MirScene()
    val park = ScenePath("park", listOf(ScenePoint(-30.0, -30.0), ScenePoint(30.0, -30.0),
        ScenePoint(0.0, 30.0)), 0xff308060.toInt(), 1.0, closed = true)
    val pin = SceneMarker("pin", ScenePoint(0.0, 0.0), image, 32.0)
    val trail = ScenePath("trail", listOf(ScenePoint(-60.0, 0.0), ScenePoint(60.0, 0.0)), -1, 3.0)
    scene.replace(listOf(SceneLayer("map", listOf(park, pin, trail))))
    return scene.frame(viewport)
}

@Composable
private fun MapExample(image: SceneImage, viewport: SceneViewport, tiles: @Composable () -> Unit, select: (String?) -> Unit) {
    val frame = remember(image, viewport) { mapFrame(image, viewport) }
    MirSceneCanvas(frame, onPick = select, background = tiles, isCustomMarker = { it.id == "pin" }) {
        Canvas(Modifier) { drawCircle(Color.Red) }
    }
}

private fun imageFrame(image: SceneImage): SceneFrame {
    val scene = MirScene()
    val pin = SceneMarker("inspection", ScenePoint(4096.0, 2048.0), image, 32.0, rotation = 90.0)
    scene.replace(listOf(SceneLayer("inspection points", listOf(pin))))
    return scene.frame(SceneViewport(Camera(4096.0, 2048.0, 2.0, 0.0), 800, 600))
}

@Composable
private fun ImageViewerExample(image: SceneImage, photograph: @Composable () -> Unit, select: (String?) -> Unit) {
    MirSceneCanvas(remember(image) { imageFrame(image) }, background = photograph, onPick = select)
}
