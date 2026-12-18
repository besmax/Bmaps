/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*

class LayerNodeTest {
    private val view = SceneViewport(Camera(10.0, 20.0, 2.0, 90.0), 400, 200)
    private val center = ScenePoint(200.0, 100.0)
    private val image = SceneImage(1, 1, byteArrayOf(0, 0, 0, -1))
    private val bounds = SceneBounds(8.0, 19.0, 16.0, 23.0)
    private val pin = SceneMarker("pin", ScenePoint(10.0, 20.0), image, 12.0, opacity = .5)
    private val line = ScenePath("road", listOf(ScenePoint(0.0, 20.0), ScenePoint(20.0, 20.0)), -1, 2.0)
    private val scene = MirScene()

    @Test fun nestedPaintOrderOpacityPickingRemovalAndHiddenAncestors() {
        val road = PathLayer("roads", listOf(line))
        val pins = MarkerLayer("pins", listOf(pin), opacity = .5)
        val inner = LayerGroup("inner", listOf(pins), opacity = .5)
        val outer = LayerGroup("outer", listOf(road, inner), opacity = .5)
        val photo = ImageLayer("photo", image, bounds)
        scene.replaceLayers(listOf(outer, photo))
        val original = scene.frame(view)
        assertEquals(listOf("road", "pin", "photo"), original.items.map { it.id })
        assertEquals(listOf(.5, .0625, 1.0), original.items.map { it.opacity })
        assertEquals("pin", original.pick(center))
        scene.replaceLayers(listOf(outer.copy(children = listOf(inner, road))))
        assertEquals("road", scene.frame(view).pick(center))
        for (off in listOf(outer.copy(visible = false), outer.copy(opacity = 0.0))) {
            scene.replaceLayers(listOf(off, photo))
            assertEquals(listOf("photo"), scene.frame(view).items.map { it.id })
            assertNull(scene.frame(view).pick(center))
        }
        scene.replaceLayers(emptyList())
        assertTrue(scene.frame(view).items.isEmpty())
        assertEquals("pin", original.pick(center))
    }

    @Test fun imageAndTileProjectionUsesWorldBoundsAndStableTileIdentity() {
        val other = SceneImage(2, 1, ByteArray(8))
        val a = SceneTile(image, bounds)
        val b = SceneTile(other, SceneBounds(16.0, 19.0, 24.0, 23.0))
        val tiles = mutableListOf(a, b)
        val raster = RasterLayer("base", tiles, opacity = .25)
        val photo = ImageLayer("photo", image, bounds, opacity = .75)
        scene.replaceLayers(listOf(LayerGroup("g", listOf(raster, photo), opacity = .5)))
        tiles.clear()
        val items = scene.frame(view).items.map { assertIs<ImageItem>(it) }
        assertEquals(listOf(image, other, image), items.map { it.image })
        assertEquals(3, items.map { it.id }.distinct().size)
        assertEquals(listOf(.125, .125, .375), items.map { it.opacity })
        assertEquals("photo", items.last().id)
        for (item in listOf(items.first(), items.last())) {
            assertEquals(ScenePoint(198.0, 104.0), item.center)
            assertEquals(16.0, item.widthPx)
            assertEquals(8.0, item.heightPx)
            assertEquals(90.0, item.rotation)
        }
        scene.replaceLayers(listOf(raster.copy(tiles = listOf(b, a))))
        val moved = view.copy(camera = Camera(12.0, 21.0, 5.0, -37.0))
        val reversed = scene.frame(moved)
        assertEquals(items.take(2).reversed().map { it.id }, reversed.items.map { it.id })
        val tile = assertIs<ImageItem>(reversed.items.last())
        assertEquals(center, tile.center)
        assertEquals(40.0, tile.widthPx)
        assertEquals(-37.0, tile.rotation)
        assertNull(reversed.pick(center))
    }

    @Test fun equalBoundsKeepSeparateTileOwnersAndDoNotCapturePicks() {
        val tile = SceneTile(image, bounds)
        val raster = RasterLayer("base", listOf(tile, tile))
        scene.replaceLayers(listOf(MarkerLayer("pins", listOf(pin)), raster, raster.copy(id = "labels")))
        val frame = scene.frame(view)
        assertEquals(5, frame.items.size)
        assertEquals(5, frame.items.map { it.id }.distinct().size)
        assertEquals("pin", frame.pick(center))
        scene.replaceLayers(listOf(raster.copy(visible = false)))
        assertTrue(scene.frame(view).items.isEmpty())
    }

    @Test fun deeplyNestedGroupsAreIterativeAndRepeatedNodesAreRejected() {
        var node: LayerNode = MarkerLayer("pins", listOf(pin))
        repeat(4096) { node = LayerGroup("level-$it", listOf(node)) }
        scene.replaceLayers(listOf(node))
        assertEquals("pin", scene.frame(view).pick(center))
        val children = mutableListOf<LayerNode>()
        val cycle = LayerGroup("recursive", children)
        children.add(cycle)
        assertFailsWith<IllegalArgumentException> { scene.replaceLayers(listOf(cycle)) }
        assertEquals("pin", scene.frame(view).pick(center))
    }

    @Test fun polygonClosureAndSnapshotOwnership() {
        val points = mutableListOf(ScenePoint(0.0, 10.0), ScenePoint(20.0, 10.0), ScenePoint(10.0, 30.0))
        val path = line.copy(points = points, opacity = .5)
        val children = mutableListOf<LayerNode>(PolygonLayer("areas", listOf(path), opacity = .5))
        scene.replaceLayers(listOf(LayerGroup("g", children)))
        children.clear()
        points.clear()
        val frame = scene.frame(view)
        val area = assertIs<PathItem>(frame.items.single())
        assertTrue(area.closed)
        assertEquals(.25, area.opacity)
        assertEquals("road", frame.pick(center))
        assertFailsWith<IllegalArgumentException> { scene.replaceLayers(listOf(PolygonLayer("bad", listOf(line)))) }
        assertEquals(frame.items, scene.frame(view).items)
    }

    @Test fun clusteredMarkersRetainLeafScopeAndSelectedArtworkAcrossBothApis() {
        val artwork = SceneImage(1, 1, ByteArray(4))
        val icons = mutableMapOf(ClusterLod.DETAIL to artwork)
        val marker = pin.copy(clusterGroup = "friends", images = icons)
        val pins = mutableListOf(marker, marker.copy(id = "b"), marker.copy(id = "c"))
        val layers = listOf(MarkerLayer("one", pins), MarkerLayer("two", listOf(marker.copy(id = "d"))))
        scene.replaceLayers(listOf(LayerGroup("parent", layers)))
        pins.clear()
        icons.clear()
        val frame = scene.frame(view, selectedId = pin.id)
        val items = frame.items.map { assertIs<MarkerItem>(it) }
        assertEquals(listOf("one", "one", "two"), items.map { it.layerId })
        assertSame(artwork, items.first().image)
        assertEquals(listOf("b", "c"), items[1].members)
        assertEquals("d", frame.pick(center))
        scene.replace(listOf(SceneLayer("legacy", listOf(pin))))
        assertEquals("legacy", assertIs<MarkerItem>(scene.frame(view).items.single()).layerId)
    }

    @Test fun invalidUpdatesAreAtomicEvenForHiddenNodesAndGeneratedIds() {
        scene.replaceLayers(listOf(RasterLayer("base", listOf(SceneTile(image, bounds)))))
        val before = scene.frame(view).items
        val pins = MarkerLayer("pins", listOf(pin))
        val bad = listOf(
            LayerGroup("pins", emptyList()),
            PathLayer("roads", listOf(line.copy(id = pin.id)), visible = false),
            ImageLayer(pin.id, image, bounds),
            LayerGroup("bad", emptyList(), opacity = Double.NaN),
            MarkerLayer("other", listOf(pin.copy(id = "@mir:group:x"))),
            MarkerLayer("other", listOf(pin.copy(id = before.single().id))),
            MarkerLayer("other", listOf(pin.copy(id = "x", opacity = 1.1))),
            RasterLayer(" ", emptyList()),
        )
        for (node in bad) {
            assertFailsWith<IllegalArgumentException> {
                scene.replaceLayers(listOf(pins, LayerGroup("hidden", listOf(node), visible = false),
                    RasterLayer("base", listOf(SceneTile(image, bounds)))))
            }
            assertEquals(before, scene.frame(view).items)
        }
        assertFailsWith<IllegalArgumentException> { SceneBounds(3.0, 0.0, 3.0, 1.0) }
        assertFailsWith<IllegalArgumentException> { SceneBounds(0.0, 3.0, 1.0, 2.0) }
        assertFailsWith<IllegalArgumentException> { SceneBounds(0.0, 0.0, Double.POSITIVE_INFINITY, 1.0) }
    }

    @Test fun imageMotionUsesTheSameClockAndWorldTranslationAsMarkers() {
        scene.replaceLayers(listOf(ImageLayer("photo", image, bounds, opacity = .5)))
        val base = scene.frame(view)
        val timeline = SceneTimeline()
        timeline.animate("photo", ScenePose(x = 4.0, scale = 2.0, rotation = 60.0, opacity = .5), 0, 100)
        val half = timeline.sample(base, 50)
        val item = assertIs<ImageItem>(half.items.single())
        assertEquals(ScenePoint(198.0, 108.0), item.center)
        assertEquals(24.0, item.widthPx)
        assertEquals(12.0, item.heightPx)
        assertEquals(.375, item.opacity)
        assertEquals(120.0, item.rotation)
        assertNull(half.pick(item.center))
        timeline.cancel("photo", 50)
        assertEquals(half.items, timeline.sample(base, 100).items)
        timeline.remove("photo")
        assertEquals(base.items, timeline.sample(base, 100).items)
    }
}
