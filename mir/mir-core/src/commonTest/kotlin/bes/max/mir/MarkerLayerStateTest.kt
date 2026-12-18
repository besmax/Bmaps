/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.*

class MarkerLayerStateTest {
    private val image = SceneImage(1, 1, byteArrayOf(12, 34, 56, -1))
    private fun pin(id: String) = SceneMarker(id, ScenePoint(0.0, 0.0), image, 32.0)

    @Test
    fun liveNavigatorPublishesOneRevisionPerEffectiveCommit() = runTest {
        val layer = MarkerLayerState("navigation")
        val revisions: StateFlow<Long> = layer.revisions
        val observed = mutableListOf<Long>()
        val observer = launch(start = CoroutineStart.UNDISPATCHED) { revisions.take(3).toList(observed) }
        assertEquals(0L, layer.revision)
        assertTrue(layer.visible)
        assertEquals(1.0, layer.opacity)
        assertNull(layer.selectedId)
        layer.transaction {
            add(pin("arrow"))
            update("arrow") { it.copy(rotation = 90.0) }
            select("arrow")
            opacity = .6
            assertEquals(90.0, this["arrow"]?.rotation)
            assertNull(layer["arrow"])
            assertEquals(0L, revisions.value)
        }
        yield()
        layer.transaction { }
        layer.visible = true
        layer.opacity = .6
        layer.update(checkNotNull(layer["arrow"]))
        layer.selectedId = "arrow"
        assertEquals(1L, layer.revision)
        layer.update("arrow") { it.copy(point = ScenePoint(11.0, 3.0)) }
        observer.join()
        assertEquals(listOf(0L, 1L, 2L), observed)
        assertEquals("arrow", layer.selectedId)
        assertEquals(11.0, layer["arrow"]?.point?.x)
        layer.select(null)
        assertNull(layer.selectedId)
        layer.visible = false
        assertEquals(SceneLayer("navigation", listOf(layer["arrow"]!!), false, .6), layer.snapshot())
        assertEquals(4L, layer.revision)
    }

    @Test
    fun rejectedEditCancellationAndReentryLeaveNoPartialChanges() {
        assertFailsWith<IllegalArgumentException> { MarkerLayerState(" ") }
        val layer = MarkerLayerState("stops")
        layer.transaction { add(pin("a")); add(pin("b")); select("b") }
        val before = layer.snapshot()
        assertFailsWith<IllegalArgumentException> {
            layer.transaction {
                remove("b")
                visible = false
                opacity = .1
                add(pin("c"))
                update(pin("a").copy(sizePx = 64.0))
                add(pin("a"))
            }
        }
        assertFailsWith<CancellationException> {
            layer.transaction { remove("a"); throw CancellationException("cancelled") }
        }
        assertFailsWith<IllegalStateException> {
            layer.transaction { add(pin("new")); layer.remove("b") }
        }
        assertFailsWith<IllegalArgumentException> { layer.update("a") { pin("b") } }
        assertFailsWith<IllegalArgumentException> { layer.update(pin("missing")) }
        assertFailsWith<IllegalArgumentException> { layer.remove("missing") }
        assertFailsWith<IllegalArgumentException> { layer.select("missing") }
        assertFailsWith<IllegalArgumentException> { layer.add(pin("  ")) }
        assertFailsWith<IllegalArgumentException> { layer.add(pin("@mir:group:1:a")) }
        assertFailsWith<IllegalArgumentException> { layer.add(pin("c").copy(opacity = Double.NaN)) }
        assertFailsWith<IllegalArgumentException> { layer.opacity = -1.0 }
        assertFailsWith<IllegalArgumentException> { layer.opacity = Double.NaN }
        assertEquals(before, layer.snapshot())
        assertEquals("b", layer.selectedId)
        assertEquals(1L, layer.revisions.value)
        layer.remove("b")
        assertNull(layer.selectedId)
        assertEquals(2L, layer.revision)
    }

    @Test
    fun readOnlyViewAndOwnedLodImagesSurviveCallerMutationAndSnapshotReuse() {
        val layer = MarkerLayerState("image")
        val originals = mutableMapOf(ClusterLod.DETAIL to image)
        val view: Collection<SceneMarker> = layer.markers
        layer.transaction {
            add(pin("a").copy(images = originals))
            originals.clear()
            add(pin("b"))
            add(pin("c"))
        }
        val snapshot = layer.snapshot()
        val owned = layer["a"]!!.images
        assertSame(image, owned[ClusterLod.DETAIL])
        assertFails { (owned as MutableMap<ClusterLod, SceneImage>).clear() }
        assertFails { (view as MutableCollection<SceneMarker>).clear() }
        assertFails { (view.iterator() as MutableIterator<SceneMarker>).apply { next(); remove() } }
        layer.transaction {
            update(pin("c").copy(rotation = 45.0))
            remove("b")
            add(pin("d"))
            add(pin("b"))
        }
        assertSame(view, layer.markers)
        assertEquals(listOf("a", "c", "d", "b"), view.map { it.id })
        assertEquals(listOf("a", "b", "c"), snapshot.objects.map { it.id })
        assertEquals(0.0, (snapshot.objects.last() as SceneMarker).rotation)
        val replacements = mutableMapOf(ClusterLod.ICON to image)
        layer.update(pin("a").copy(images = replacements))
        replacements.clear()
        assertSame(image, layer["a"]!!.images[ClusterLod.ICON])
        assertSame(image, owned[ClusterLod.DETAIL])
    }

    @Test
    fun expiredReceiversCannotPublishAndReinsertionsHaveNewPositions() {
        val layer = MarkerLayerState("places")
        lateinit var expired: MarkerLayerState.Transaction
        layer.transaction {
            expired = this
            add(pin("a"))
            add(pin("b"))
            select("a")
        }
        layer.transaction {
            assertFailsWith<IllegalStateException> { expired.remove("b") }
            assertFailsWith<IllegalStateException> { expired.opacity = .2 }
            add(pin("temporary"))
            remove("temporary")
            update(pin("a").copy(sizePx = 40.0))
            update(pin("a"))
        }
        assertEquals(1L, layer.revision)
        layer.transaction {
            remove("a")
            assertNull(this["a"])
            add(pin("c"))
            add(pin("a"))
        }
        assertEquals(listOf("b", "c", "a"), layer.markers.map { it.id })
        assertNull(layer.selectedId)
        assertEquals(2L, layer.revision)
    }

    @Test
    fun sceneReceivesGroupExclusionsManualSelectionAndDetailOverride() {
        val layer = MarkerLayerState("places")
        layer.transaction {
            for (id in listOf("a", "b", "c")) add(pin(id).copy(clusterGroup = "friends"))
            add(pin("free").copy(detail = ClusterLod.ICON))
            selectedId = "c"
        }
        val scene = MirScene()
        scene.replace(listOf(layer.snapshot()))
        val frame = scene.frame(SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 800, 600), layer.selectedId)
        val pins = frame.items.filterIsInstance<MarkerItem>()
        assertEquals(listOf(listOf("a", "b"), listOf("c"), listOf("free")), pins.map { it.members })
        assertEquals(ClusterLod.DETAIL, pins[1].detail)
        assertEquals(ClusterLod.ICON, pins[2].detail)
        assertEquals("free", frame.pick(ScenePoint(400.0, 300.0)))
    }

    @Test
    fun oneEditInOneHundredThousandPreservesViewOrderAndUntouchedInstances() {
        val layer = MarkerLayerState("catalog")
        layer.transaction { repeat(100_000) { add(pin(it.toString())) } }
        val view = layer.markers
        val before = view.toList()
        assertEquals(100_000, before.size)
        layer.update("50000") { it.copy(point = ScenePoint(125.0, 99.0)) }
        assertSame(view, layer.markers)
        assertEquals(100_000, view.size)
        assertEquals(2L, layer.revision)
        assertEquals(ScenePoint(125.0, 99.0), layer["50000"]?.point)
        view.forEachIndexed { index, marker ->
            if (index != 50_000) assertSame(before[index], marker)
            else assertSame(layer["50000"], marker)
        }
        assertFailsWith<IllegalArgumentException> {
            layer.transaction { remove("50000"); update(pin("50000")) }
        }
        assertEquals(100_000, view.size)
        assertEquals(2L, layer.revision)
    }
}
