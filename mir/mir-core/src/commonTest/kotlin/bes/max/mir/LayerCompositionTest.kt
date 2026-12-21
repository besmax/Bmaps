/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*

class LayerCompositionTest {
    private val view = SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 8, 8)
    private val scene = MirScene()
    private val center = ScenePoint(4.0, 4.0)
    private val points = listOf(ScenePoint(-2.0, .0), ScenePoint(2.0, .0))
    private fun path(id: String, color: Int) = PathLayer("layer-$id", listOf(ScenePath(id, points, color, 2.0)))
    private val red = path("red", 0xffff0000.toInt())
    private val blue = path("blue", 0xff0000ff.toInt())
    private val group = LayerGroup("both", listOf(red, blue))

    private fun frame(root: LayerNode, vararg opacity: Pair<String, Double>): SceneFrame {
        scene.replaceLayers(listOf(root), mapOf(*opacity))
        return scene.frame(view)
    }

    private fun SceneFrame.pixel() = referencePixel { (it as PathItem).colorArgb }

    @Test fun inheritedAlphaBlendsTwiceAndIsolationBlendsOnce() {
        val inherited = frame(group.copy(opacity = .5))
        assertTrue(inherited.isolation.isEmpty())
        assertEquals(0xc0400080.toInt(), inherited.pixel())
        val isolated = frame(group, "both" to .5)
        assertEquals(0x80000080.toInt(), isolated.pixel())
        assertEquals("blue", isolated.pick(center))
        assertEquals(0x80800000.toInt(), frame(group.copy(children = listOf(blue, red)), "both" to .5).pixel())
    }

    @Test fun nestedAndInheritedMultipliersApplyAtEachBoundary() {
        val outer = LayerGroup("outer", listOf(group))
        assertEquals(0x40000040, frame(outer.copy(opacity = .5), "both" to .5).pixel())
        assertEquals(0x40000040, frame(outer, "outer" to .5, "both" to .5).pixel())
        assertEquals(0x60200040, frame(group.copy(opacity = .5), "both" to .5).pixel())
    }

    @Test fun transparentRgbAndZeroGroupsCannotLeakOrClaimSelection() {
        val clear = path("clear", 0x00ffffff)
        assertEquals(0, frame(clear).pixel())
        val hidden = frame(group, "both" to .0)
        assertEquals(0, hidden.pixel())
        assertNull(hidden.pick(center))
        assertTrue(hidden.items.isEmpty())
        assertEquals(0x01010000, frame(LayerGroup("g", listOf(red)), "g" to .5 / 255).pixel())
    }

    @Test fun paintOrderAndTimelinePreserveBoundariesAcrossEmptyGroups() {
        val background = path("base", 0xff00ff00.toInt())
        val root = LayerGroup("root", listOf(background, LayerGroup("empty", emptyList()), group))
        val base = frame(root, "empty" to .5, "both" to .5)
        assertEquals(0xff007f80.toInt(), base.pixel())
        val clock = SceneTimeline()
        clock.animate("blue", ScenePose(opacity = .0), 0, 100)
        val end = clock.sample(base, 100)
        assertEquals(0xff807f00.toInt(), end.pixel())
        assertEquals("red", end.pick(center))
        assertEquals(0xff007f80.toInt(), base.pixel())
    }

    @Test fun invalidGroupsFailBeforePublicationAndLegacyUpdatesClearIsolation() {
        frame(group, "both" to .5)
        for (invalid in listOf("both" to Double.NaN, "both" to 1.1, "missing" to .5, "layer-red" to .5)) {
            assertFailsWith<IllegalArgumentException> { frame(group, invalid) }
        }
        assertFailsWith<IllegalArgumentException> { frame(group.copy(children = listOf(red, red)), "both" to .0) }
        assertEquals(0x80000080.toInt(), scene.frame(view).pixel())
        scene.replaceLayers(listOf(group))
        assertTrue(scene.frame(view).isolation.isEmpty())
        assertEquals(0xff0000ff.toInt(), scene.frame(view).pixel())
    }

    @Test fun groupingUsesProjectedItemCountsAfterClustering() {
        val image = SceneImage(1,1,byteArrayOf(-1,-1,-1,-1))
        val pin = SceneMarker("a", ScenePoint(.0,.0), image, 4.0, clusterGroup = "pins")
        val layer = MarkerLayer("pins", listOf(pin, pin.copy(id = "b")))
        val root = LayerGroup("all", listOf(layer, group))
        val result = frame(root, "both" to .5)
        assertEquals(3, result.items.size)
        assertEquals(0xff007f80.toInt(), result.referencePixel {
            if (it is PathItem) it.colorArgb else 0xff00ff00.toInt()
        })
    }
}

class TransparentLayerCompositionTest {
    @Test fun subByteGroupDoesNotHideTheUnderlyingTapTarget() {
        val scene = MirScene()
        val view = SceneViewport(Camera(.0, .0, 1.0, .0), 8, 8)
        val line = ScenePath("base", listOf(ScenePoint(-2.0,.0), ScenePoint(2.0,.0)), -1, 2.0)
        val back = PathLayer("back", listOf(line))
        val front = PathLayer("front", listOf(line.copy(id = "hidden")))
        scene.replaceLayers(listOf(back, LayerGroup("group", listOf(front))), mapOf("group" to .49 / 255))
        val result = scene.frame(view)
        assertEquals(-1, result.referencePixel { if (it.id == "base") -1 else 0xff000000.toInt() })
        assertEquals("base", result.pick(ScenePoint(4.0, 4.0)))
    }
}
