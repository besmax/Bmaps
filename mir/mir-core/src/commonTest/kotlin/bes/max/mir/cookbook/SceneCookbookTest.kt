/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.cookbook

import bes.max.mir.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Executable scene recipes for a JVM or mobile common test target. */
class SceneCookbookTest {
    private val viewport = SceneViewport(Camera(0.0, 0.0, 2.0, 0.0), 400, 200)
    private val center = ScenePoint(200.0, 100.0)
    private val blue = SceneImage(1, 1, byteArrayOf(0, 90, -1, -1))
    private val green = SceneImage(1, 1, byteArrayOf(0, -96, 90, -1))

    /** Projects a world point and picks the same frame the presenter receives. */
    @Test
    fun firstPin() {
        val image = SceneImage(1, 1, byteArrayOf(0, 90, -1, -1))
        val pin = SceneMarker("gate", ScenePoint(4.0, 2.0), image, 24.0)
        val scene = MirScene()
        scene.replaceLayers(listOf(MarkerLayer("entrances", listOf(pin))))
        val view = SceneViewport(Camera(0.0, 0.0, 2.0, 0.0), 400, 200)
        val frame = scene.frame(view)
        assertEquals("gate", frame.pick(ScenePoint(208.0, 104.0)))
        assertNull(frame.pick(ScenePoint(10.0, 10.0)))
    }

    /** Reorders overlays and hides them without losing the previous snapshot. */
    @Test
    fun offlineMap() {
        val west = SceneTile(blue, SceneBounds(-100.0, -50.0, 0.0, 50.0))
        val east = SceneTile(green, SceneBounds(0.0, -50.0, 100.0, 50.0))
        val base = RasterLayer("base", listOf(west, east))
        val park = ScenePath("park", listOf(
            ScenePoint(-40.0, -30.0), ScenePoint(40.0, -30.0),
            ScenePoint(40.0, 30.0), ScenePoint(-40.0, 30.0),
        ), 0xff36845b.toInt(), 1.0, closed = true)
        val route = ScenePath("trail", listOf(ScenePoint(-50.0, 0.0), ScenePoint(50.0, 0.0)),
            0xff1a4a99.toInt(), 4.0)
        val areas = PolygonLayer("areas", listOf(park))
        val paths = PathLayer("paths", listOf(route))
        val gate = SceneMarker("gate", ScenePoint(0.0, 0.0), blue, 24.0, opacity = 0.5)
        val pins = MarkerLayer("entrances", listOf(gate), opacity = 0.5)
        val overlays = LayerGroup("overlays", listOf(areas, paths, pins), opacity = 0.5)
        val scene = MirScene()
        scene.replaceLayers(listOf(base, overlays))
        val shown = scene.frame(viewport)
        assertEquals(2, shown.items.filterIsInstance<ImageItem>().size)
        assertEquals(0.125, shown.items.filterIsInstance<MarkerItem>().single().opacity)
        assertEquals("gate", shown.pick(center))
        assertEquals("park", shown.pick(ScenePoint(200.0, 140.0)))
        assertNull(shown.pick(ScenePoint(12.0, 10.0)))

        val reordered = LayerGroup("overlays", listOf(areas, pins, paths))
        scene.replaceLayers(listOf(base, reordered))
        assertEquals("trail", scene.frame(viewport).pick(center))
        scene.replaceLayers(listOf(base, LayerGroup("overlays", listOf(pins), visible = false)))
        assertNull(scene.frame(viewport).pick(center))
        assertEquals("gate", shown.pick(center))
    }

    /** Uses one image pixel per world unit and preserves a noncentral gesture anchor. */
    @Test
    fun inspectImage() {
        val photo = SceneImage(2, 1, byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -1))
        val image = ImageLayer("photo", photo, SceneBounds(0.0, 0.0, 2.0, 1.0))
        val defect = SceneMarker("scratch", ScenePoint(1.5, 0.5), blue, 12.0)
        val scene = MirScene()
        scene.replaceLayers(listOf(image, MarkerLayer("inspection", listOf(defect))))
        val initial = SceneViewport(Camera(1.0, 0.5, 100.0, 0.0), 400, 200)
        val pixel = initial.project(defect.point)
        val dx = pixel.x - initial.width * 0.5
        val dy = pixel.y - initial.height * 0.5
        val changed = initial.apply(CameraCommand.Pinch(dx, dy, 1.5))
            .apply(CameraCommand.Rotate(dx, dy, 90.0))
        val frame = scene.frame(changed)
        val background = assertIs<ImageItem>(frame.items.first())
        assertSame(photo, background.image)
        assertEquals(300.0, background.widthPx, 1e-8)
        assertEquals(150.0, background.heightPx, 1e-8)
        assertEquals(90.0, background.rotation, 1e-8)
        assertEquals("scratch", frame.pick(pixel))
        assertEquals(defect.point.x, changed.unproject(pixel).x, 1e-8)
        assertEquals(defect.point.y, changed.unproject(pixel).y, 1e-8)
        assertNull(frame.pick(background.center))
    }

    /** Excludes the navigation cursor from the group and keeps a selected place independent. */
    @Test
    fun liveNavigator() {
        val stop = SceneMarker("stop", ScenePoint(2.0, 2.0), green, 14.0, clusterGroup = "stops")
        val bench = stop.copy(id = "bench", point = ScenePoint(3.0, 2.0))
        val cursor = SceneMarker("gps", ScenePoint(0.0, 0.0), blue, 20.0)
        val scene = MirScene(clusterCellPx = 56.0)
        fun update(fix: SceneMarker) {
            scene.replaceLayers(listOf(MarkerLayer("navigation", listOf(stop, bench, fix))))
        }
        update(cursor)
        val initial = scene.frame(viewport)
        val cluster = initial.items.filterIsInstance<MarkerItem>().single { it.members.size == 2 }
        assertEquals(setOf("bench", "stop"), cluster.members.toSet())
        assertEquals("gps", initial.pick(center))

        val free = viewport.apply(CameraCommand.Pan(30.0, 0.0))
        val next = cursor.copy(point = ScenePoint(24.0, 5.0), rotation = 30.0)
        update(next)
        val inspecting = scene.frame(free, selectedId = "stop")
        assertEquals("gps", inspecting.pick(free.project(next.point)))
        assertEquals(ClusterLod.DETAIL, inspecting.items.filterIsInstance<MarkerItem>().single { it.id == "stop" }.detail)
        val follow = free.apply(CameraCommand.Set(free.camera.copy(centerX = next.point.x, centerY = next.point.y)))
        assertEquals("gps", scene.frame(follow).pick(center))
    }

    /** Publishes two inserts in one transaction and projects a committed snapshot. */
    @Test
    fun markerBatch() {
        val state = MarkerLayerState("places")
        val before = state.revisions.value
        state.transaction {
            add(SceneMarker("gate", ScenePoint(0.0, 0.0), blue, 24.0))
            add(SceneMarker("bench", ScenePoint(32.0, 0.0), green, 16.0))
        }
        assertTrue(state.revisions.value > before)
        val snapshot = state.snapshot()
        assertEquals(2, snapshot.objects.size)
        val scene = MirScene()
        scene.replace(listOf(snapshot))
        assertEquals("gate", scene.frame(viewport, state.selectedId).pick(center))
    }

    /** Samples fresh projections at monotonic times and releases a frozen track. */
    @Test
    fun animateRouteAndCursor() {
        val route = ScenePath("route", listOf(ScenePoint(0.0, 0.0), ScenePoint(40.0, 0.0)), -1, 4.0)
        val cursor = SceneMarker("gps", route.points.first(), blue, 16.0)
        val scene = MirScene()
        scene.replaceLayers(listOf(PathLayer("trail", listOf(route)), MarkerLayer("position", listOf(cursor))))
        val clock = SceneTimeline()
        val end = 400_000_000L
        clock.animate("route", ScenePose(reveal = 0.0), now = 0L, duration = 0L)
        clock.animate("route", ScenePose(), now = 0L, duration = end)
        clock.animate("gps", ScenePose(x = 40.0, rotation = 90.0), now = 0L, duration = end,
            pulse = 0.25, previousImage = green)
        val halfway = clock.sample(scene.frame(viewport), end / 2)
        val pin = halfway.items.filterIsInstance<MarkerItem>().single()
        assertEquals(ScenePoint(240.0, 100.0), pin.center)
        assertEquals(pin.center, halfway.items.filterIsInstance<PathItem>().single().points.last())
        assertEquals(20.0, pin.sizePx, 1e-8)
        assertEquals(0.5, pin.imageMix, 1e-8)
        assertEquals("gps", halfway.pick(pin.center))
        clock.cancel("gps", end / 2)
        val settled = clock.sample(scene.frame(viewport), end)
        assertEquals(pin.center, settled.items.filterIsInstance<MarkerItem>().single().center)
        assertFalse(clock.running(end))
        clock.remove("route")
        clock.remove("gps")
        assertEquals("gps", clock.sample(scene.frame(viewport), end).pick(center))
    }
}
