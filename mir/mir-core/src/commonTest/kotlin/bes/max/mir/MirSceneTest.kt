/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*

class MirSceneTest {
    private val view = SceneViewport(Camera(0.0, 0.0, 2.0, 90.0), 400, 200)
    private val image = SceneImage(1, 1, byteArrayOf(0, 0, 0, -1))
    private val pin = SceneMarker("a", ScenePoint(0.0, 0.0), image, 32.0)

    @Test fun cameraWorksForUnboundedImageCoordinatesAndKeepsFocus() {
        val anchor = ScenePoint(220.0, 150.0)
        val world = view.unproject(anchor)
        assertEquals(25.0, world.x, 1e-8)
        assertEquals(-10.0, world.y, 1e-8)
        val moved = view.apply(CameraCommand.Pinch(20.0, 50.0, 3.0))
            .apply(CameraCommand.Rotate(20.0, 50.0, -47.0)).apply(CameraCommand.Pan(4.0, -3.0))
        assertEquals(224.0, moved.project(world).x, 1e-8)
        assertEquals(147.0, moved.project(world).y, 1e-8)
        assertFailsWith<IllegalArgumentException> { view.apply(CameraCommand.Pinch(0.0, 0.0, 0.0)) }
    }

    @Test fun ownershipLayerOrderAndFailedUpdatesPreserveOldFrames() {
        val points = mutableListOf(ScenePoint(-40.0, 0.0), ScenePoint(40.0, 0.0))
        val road = ScenePath("road", points, -1, 6.0)
        val scene = MirScene()
        scene.replace(listOf(SceneLayer("a", listOf(road)), SceneLayer("b", listOf(pin))))
        points.clear()
        val first = scene.frame(view)
        assertEquals("a", first.pick(ScenePoint(200.0, 100.0)))
        assertEquals("road", first.pick(ScenePoint(201.0, 50.0)))
        assertNull(first.pick(ScenePoint(205.0, 50.0)))
        assertFailsWith<IllegalArgumentException> { scene.replace(listOf(SceneLayer("a", listOf(pin, pin)))) }
        assertEquals(first.items, scene.frame(view).items)
        scene.replace(emptyList())
        assertNull(scene.frame(view).pick(ScenePoint(200.0, 100.0)))
        assertEquals("a", first.pick(ScenePoint(200.0, 100.0)))
    }

    @Test fun selectedAndIndependentObjectsNeverJoinAGroupAndExplicitDetailWins() {
        val group = pin.copy(clusterGroup = "friends")
        val scene = MirScene()
        scene.replace(listOf(SceneLayer("pins", listOf(group, group.copy(id = "b"),
            group.copy(id = "c", detail = ClusterLod.DOT), pin.copy(id = "gps", detail = ClusterLod.ICON)))))
        val items = scene.frame(view, selectedId = "c").items.filterIsInstance<MarkerItem>()
        assertEquals(listOf(listOf("a", "b"), listOf("c"), listOf("gps")), items.map { it.members })
        assertEquals(ClusterLod.DOT, items[1].detail)
        assertEquals(ClusterLod.ICON, items[2].detail)
        assertEquals(items.first().id, scene.frame(view, selectedId = "c").items.first().id)
    }

    @Test fun rotatedAlphaPickingUsesOwnedImageAndPolygonFill() {
        val bytes = byteArrayOf(0,0,0,-1, 0,0,0,0)
        val art = SceneImage(2, 1, bytes)
        bytes.fill(0)
        art.copyRgba().fill(0)
        val square = ScenePath("area", listOf(ScenePoint(-20.0,-20.0), ScenePoint(20.0,-20.0),
            ScenePoint(20.0,20.0), ScenePoint(-20.0,20.0)), -1, 1.0, closed = true)
        val scene = MirScene()
        scene.replace(listOf(SceneLayer("image", listOf(square, pin.copy(image = art, rotation = 90.0)))))
        val frame = scene.frame(view)
        assertEquals("a", frame.pick(ScenePoint(200.0, 92.0)))
        assertEquals("area", frame.pick(ScenePoint(200.0, 108.0)))
        assertNull(frame.pick(ScenePoint(0.0, 0.0)))
    }

    @Test fun cameraPanAndRotationKeepClusterIdentity() {
        val group = pin.copy(clusterGroup = "friends", point = ScenePoint(1.0, 1.0))
        val scene = MirScene()
        scene.replace(listOf(SceneLayer("pins", listOf(group, group.copy(id = "b", point = ScenePoint(3.0, 3.0))))))
        val first = scene.frame(view).items.single()
        val moved = view.copy(camera = Camera(-10.0, 0.0, 2.0, 0.0))
        assertEquals(first.id, scene.frame(moved).items.single().id)
    }
}
