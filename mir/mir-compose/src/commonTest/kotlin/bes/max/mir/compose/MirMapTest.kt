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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import bes.max.mir.*
import bes.max.mir.LayerGroup as CoreGroup
import bes.max.mir.MarkerLayer as CoreMarkers
import kotlin.test.*

class MirMapTest {
    private val image = SceneImage(1, 1, byteArrayOf(-1, -1, -1, -1))
    private val viewport = SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 200, 200)
    private val pin = SceneMarker("pin", ScenePoint(0.0, 0.0), image, 12.0)
    private val other = pin.copy(id = "other", point = ScenePoint(24.0, 0.0))
    private val center = ScenePoint(100.0, 100.0)
    private val normal: @Composable (MarkerItem) -> Unit = {}
    private val selected: @Composable (MarkerItem) -> Unit = {}
    private val badge: @Composable (MarkerItem) -> Unit = {}
    private val bubble: @Composable (MarkerItem) -> Unit = {}

    @Test
    fun groupPreservesPaintOrderAndSlotsAtEachMarkerDepth() {
        val scope = MapScope().apply {
            LayerGroup("map", opacity = .5) {
                layer(ImageLayer("background", image, SceneBounds(-50.0, -50.0, 50.0, 50.0)))
                MarkerLayer("pins", listOf(pin), opacity = .5, selectedContent = selected, callout = bubble)
                layer(PathLayer("route", listOf(ScenePath("line", listOf(
                    ScenePoint(-20.0, 0.0), ScenePoint(20.0, 0.0)), -1, 2.0))))
                MarkerLayer("other pins", listOf(other), mode = MarkerMode.Compose, markerContent = normal)
            }
        }
        val model = scope.resolve(emptyMap(), "pin")
        val frame = model.frame(viewport)
        val runs = sceneRuns(frame.items, model.selectedId, scope::slots)
        assertEquals(5, runs.size)
        assertEquals(CanvasRun(0, 1), runs.first())
        val custom = assertIs<CustomMarker>(runs[1])
        assertSame(selected, custom.content)
        assertEquals(.25, custom.item.opacity)
        assertEquals("pins", custom.item.layerId)
        assertSame(bubble, assertIs<MarkerCallout>(runs[2]).content)
        assertEquals(CanvasRun(2, 3), runs[3])
        assertSame(normal, assertIs<CustomMarker>(runs[4]).content)
        assertEquals("line", frame.pick(center))
        assertEquals("pin", frame.pick(ScenePoint(100.0, 103.0)))
    }

    @Test
    fun hybridUsesOnlyTheOwningLayersBadgeAndPromotesSelectedMembers() {
        val a = pin.copy(clusterGroup = "group")
        val b = other.copy(clusterGroup = "group")
        val scope = MapScope().apply {
            MarkerLayer("one", listOf(a, b), clusterContent = badge, selectedContent = selected,
                isCustomMarker = { it.id == "other" }, markerContent = normal)
            MarkerLayer("two", listOf(a.copy(id = "a"), b.copy(id = "b")))
        }
        val grouped = scope.resolve(emptyMap(), null).frame(viewport)
        val runs = sceneRuns(grouped.items, null, scope::slots)
        val cluster = assertIs<CustomMarker>(runs.first())
        assertEquals(setOf("pin", "other"), cluster.item.members.toSet())
        assertSame(badge, cluster.content)
        assertEquals(CanvasRun(1, 2), runs.last())
        val expanded = scope.resolve(emptyMap(), "pin").frame(viewport)
        val split = sceneRuns(expanded.items, "pin", scope::slots)
        assertSame(selected, assertIs<CustomMarker>(split[0]).content)
        assertSame(normal, assertIs<CustomMarker>(split[1]).content)
        assertEquals(CanvasRun(2, 3), split.last())
    }

    @Test
    fun nativeCalloutSplitsCanvasAfterAnchorAndMissingSlotsKeepArtwork() {
        val scope = MapScope().apply {
            MarkerLayer("native", listOf(pin), mode = MarkerMode.Native, selectedContent = selected,
                callout = bubble, markerContent = normal)
            MarkerLayer("fallback", listOf(other), mode = MarkerMode.Compose)
        }
        val frame = scope.resolve(emptyMap(), "pin").frame(viewport)
        val runs = sceneRuns(frame.items, "pin", scope::slots)
        assertEquals(CanvasRun(0, 1), runs[0])
        assertEquals("pin", assertIs<MarkerCallout>(runs[1]).item.id)
        assertEquals(CanvasRun(1, 2), runs[2])
        assertEquals("pin", frame.pick(center))
        assertEquals(listOf(CanvasRun(0, 2)), sceneRuns(frame.items, null, scope::slots))
    }

    @Test
    fun mutableLayersFollowRevisionsAndOwnerSelectionWithoutChangingTheirState() {
        val state = MarkerLayerState("gps")
        val scope = MapScope().apply {
            LayerGroup("navigation") {
                MarkerLayer(state, selectedContent = selected)
                MarkerLayer("places", listOf(other))
            }
        }
        assertEquals(listOf(state), scope.states)
        fun resolve(id: String? = null) = scope.resolve(mapOf(state to state.captureLayer()), id)
        val before = resolve()
        val revision = state.revisions.value
        state.transaction { add(pin) }
        state.opacity = .4
        state.selectedId = pin.id
        assertTrue(state.revisions.value > revision)
        val live = resolve()
        assertNull(before.frame(viewport).pick(center))
        assertEquals("pin", live.selectedId)
        val item = assertIs<MarkerItem>(live.frame(viewport).items.first())
        assertEquals(.4, item.opacity)
        assertEquals(ClusterLod.DETAIL, item.detail)
        assertEquals("other", resolve("other").selectedId)
        assertEquals("pin", state.selectedId)
        state.visible = false
        assertNull(resolve().frame(viewport).pick(center))
        assertNull(resolve().selectedId)
    }

    @Test
    fun topmostVisibleSelectionRespectsNestedVisibilityOpacityAndOrder() {
        val first = MarkerLayerState("background").apply {
            transaction { add(pin) }
            selectedId = pin.id
        }
        val second = MarkerLayerState("foreground").apply {
            transaction { add(other) }
            selectedId = other.id
        }
        val captures = listOf(first, second).associateWith { it.captureLayer() }
        fun selected(visible: Boolean = true, opacity: Double = 1.0, swap: Boolean = false): String? {
            val scope = MapScope().apply {
                if (!swap) MarkerLayer(first)
                LayerGroup("outer", visible = visible) {
                    LayerGroup("inner", opacity = opacity) { MarkerLayer(second) }
                }
                if (swap) MarkerLayer(first)
            }
            return scope.resolve(captures, null).selectedId
        }
        assertEquals(other.id, selected())
        assertEquals(pin.id, selected(visible = false))
        assertEquals(pin.id, selected(opacity = 0.0))
        assertEquals(pin.id, selected(swap = true))
        assertEquals(other.id, second.selectedId)
    }

    @Test
    fun retainedProjectionKeepsDetailThroughEditsAndRejectsDuplicateIdsAtomically() {
        val projection = MapProjection()
        val layers = listOf(CoreMarkers("pins", listOf(pin)))
        val high = viewport.copy(camera = Camera(0.0, 0.0, 128.0, 0.0))
        val near = viewport.copy(camera = Camera(0.0, 0.0, 60.0, 0.0))
        fun detail(frame: SceneFrame) = assertIs<MarkerItem>(frame.items.single()).detail
        assertEquals(ClusterLod.DETAIL, detail(projection.frame(layers, high, null)))
        assertFailsWith<IllegalArgumentException> { projection.frame(layers + layers, near, null) }
        val edited = listOf(CoreMarkers("pins", listOf(pin.copy(sizePx = 18.0))))
        assertEquals(ClusterLod.DETAIL, detail(projection.frame(edited, near, null)))
        assertEquals(ClusterLod.ICON, detail(MapProjection().frame(edited, near, null)))
    }

    @Test
    fun interruptedMotionKeepsOneOwnerAndTheSameIdentityThroughReordering() {
        val timeline = SceneTimeline()
        val scene = MirScene()
        val pins = CoreMarkers("pins", listOf(pin))
        val places = CoreMarkers("places", listOf(other))
        scene.replaceLayers(listOf(pins, places))
        timeline.animate(pin.id, ScenePose(x = 40.0), 0L, 100L)
        val moving = timeline.sample(scene.frame(viewport), 50L)
        val anchor = assertIs<MarkerItem>(moving.items.first())
        val slots = MarkerSlots(mode = MarkerMode.Hybrid, selectedContent = selected)
        val promoted = sceneRuns(moving.items, pin.id) { slots }
        assertSame(anchor, assertIs<CustomMarker>(promoted.first()).item)
        assertEquals(CanvasRun(1, 2), promoted.last())
        timeline.animate(pin.id, ScenePose(x = -40.0), 50L, 100L)
        scene.replaceLayers(listOf(places, pins))
        val interrupted = timeline.sample(scene.frame(viewport), 50L)
        val again = assertIs<CustomMarker>(sceneRuns(interrupted.items, pin.id) { slots }.last())
        assertEquals(anchor.center, again.item.center)
        assertEquals(anchor.layerId, again.item.layerId)
        assertEquals(anchor.id, again.item.id)
        assertEquals(pin.id, interrupted.pick(anchor.center))
        assertEquals(listOf(CanvasRun(0, 2)), sceneRuns(interrupted.items, null) { slots })
        assertNull(interrupted.pick(center))
    }

    @Test
    fun rotatedImageAndRasterKeepIndependentDimensionsAndCannotStealPicks() {
        val bounds = SceneBounds(-30.0, -10.0, 30.0, 10.0)
        val scene = MirScene()
        scene.replaceLayers(listOf(CoreMarkers("pins", listOf(pin)), CoreGroup("over", listOf(
            RasterLayer("tiles", listOf(SceneTile(image, bounds))),
            ImageLayer("photo", image, bounds, opacity = .5)), opacity = .5)))
        val frame = scene.frame(viewport.copy(camera = Camera(0.0, 0.0, 2.0, 90.0)))
        val images = frame.items.filterIsInstance<ImageItem>()
        assertEquals(2, images.size)
        assertEquals(.25, images.last().opacity)
        assertEquals(120.0, images.last().widthPx, 1e-8)
        assertEquals(40.0, images.last().heightPx, 1e-8)
        assertEquals(center, images.last().center)
        assertEquals(90.0, images.last().rotation)
        val runs = sceneRuns(frame.items, null) { MarkerSlots(mode = MarkerMode.Compose, markerContent = normal) }
        assertEquals(CanvasRun(1, 3), runs.last())
        assertEquals(setOf(image), sceneImages(frame.items, runs))
        assertEquals("pin", frame.pick(center))
        assertNull(frame.pick(ScenePoint(100.0, 125.0)))
    }
}

@Composable
private fun OfflineMap(viewport: SceneViewport, tiles: List<SceneTile>, places: List<SceneMarker>) {
    MirMap(viewport, listOf(RasterLayer("base", tiles), CoreMarkers("places", places)),
        mode = MarkerMode.Compose, markerContent = { Canvas(Modifier) { drawCircle(Color.Red) } })
}

@Composable
private fun Navigator(viewport: SceneViewport, cursor: MarkerLayerState, route: ScenePath, select: (String?) -> Unit) {
    MirMap(viewport, onPick = select) {
        LayerGroup("navigation") {
            layer(PathLayer("route", listOf(route)))
            MarkerLayer(cursor, selectedContent = { Canvas(Modifier) { drawCircle(Color.Blue) } })
        }
    }
}

@Composable
private fun PhotoInspection(viewport: SceneViewport, photo: SceneImage, marks: List<SceneMarker>) {
    MirMap(viewport) {
        layer(ImageLayer("photo", photo, SceneBounds(0.0, 0.0, photo.width.toDouble(), photo.height.toDouble())))
        MarkerLayer("marks", marks, mode = MarkerMode.Native)
    }
}
