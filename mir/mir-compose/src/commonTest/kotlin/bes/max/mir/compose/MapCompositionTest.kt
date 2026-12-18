/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.remember
import bes.max.mir.*
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class MapCompositionTest {
    private val point = ScenePoint(0.0, 0.0)
    private val image = SceneImage(1, 1, byteArrayOf(0, 0, 0, -1))
    private val pin = SceneMarker("pin", point, image, 8.0)
    private val viewport = SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 40, 40)

    /** Keeps remembered overlay content with its key when the caller edits the list. */
    @Test
    fun surfaceMarkersKeepStateAcrossReorderingAndDropItOnRemoval() = inComposition { composition ->
        fun render(vararg markers: SceneMarker): Map<String, Any> {
            val identities = linkedMapOf<String, Any>()
            composition.setContent {
                KeyedSurfaceMarkers(markers.toList(), SceneMarker::id) {
                    identities[it.id] = remember { Any() }
                }
            }
            return identities
        }
        val other = pin.copy(id = "other")
        val initial = render(pin, other)
        val swapped = render(other, pin.copy(sizePx = 16.0))
        assertEquals(listOf("other", "pin"), swapped.keys.toList())
        for ((key, identity) in initial) assertSame(identity, swapped.getValue(key))
        render(other)
        val restored = render(pin, other)
        assertSame(initial.getValue("other"), restored.getValue("other"))
        assertNotSame(initial.getValue("pin"), restored.getValue("pin"))
    }

    @Test
    fun rememberedContentMovesWithItsMarkerAndLeavesOnRemoval() = inComposition { composition ->
        val scene = MirScene()
        val slots = MarkerSlots(mode = MarkerMode.Compose, callout = {}, markerContent = {})
        fun render(vararg markers: SceneMarker): Map<Pair<String, Boolean>, Any> {
            scene.replaceLayers(listOf(MarkerLayer("pins", markers.toList())))
            val runs = sceneRuns(scene.frame(viewport).items, "pin") { slots }
            val identities = mutableMapOf<Pair<String, Boolean>, Any>()
            composition.setContent {
                KeyedRuns(runs) { run ->
                    if (run is MarkerRun) identities[run.item.id to (run is MarkerCallout)] = remember { Any() }
                }
            }
            return identities
        }
        val other = pin.copy(id = "other")
        val initial = render(pin, other)
        val swapped = render(other, pin.copy(sizePx = 16.0))
        assertEquals(3, initial.size)
        for ((key, identity) in initial) assertSame(identity, swapped.getValue(key))
        render(other)
        val restored = render(pin, other)
        assertSame(initial.getValue("other" to false), restored.getValue("other" to false))
        assertNotSame(initial.getValue("pin" to false), restored.getValue("pin" to false))
    }

    @Test
    fun revisionReplacesTheSnapshotAndChangingStateWithTheSameIdRebinds() = inComposition { composition ->
        fun render(state: MarkerLayerState): MarkerLayer {
            val scope = MapScope().apply { MarkerLayer(state) }
            lateinit var model: MapModel
            composition.setContent { model = scope.observeLayers(null) }
            return model.layers.single() as MarkerLayer
        }
        val first = MarkerLayerState("live")
        val empty = render(first)
        assertSame(empty, render(first))
        first.transaction { add(pin) }
        assertEquals(listOf(pin), render(first).markers)
        val replacement = MarkerLayerState("live")
        replacement.transaction { add(pin.copy(id = "new")) }
        assertEquals("new", render(replacement).markers.single().id)
        first.visible = false
        assertEquals(true, render(replacement).visible)
    }
}

private fun inComposition(test: (Composition) -> Unit) {
    val applier = object : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = error("Unexpected UI node")
        override fun insertBottomUp(index: Int, instance: Unit) = error("Unexpected UI node")
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }
    val recomposer = Recomposer(Dispatchers.Unconfined)
    val composition = Composition(applier, recomposer)
    try {
        test(composition)
    } finally {
        composition.dispose()
        recomposer.cancel()
    }
}
