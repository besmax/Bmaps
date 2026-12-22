/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.integration.composeMarkers

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapMarkerArtwork
import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.MapMarkerLayer
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.core.mapengine.overlay.MapMarkerPose
import bes.max.bmaps.core.mapengine.overlay.MapMarkerStats
import bes.max.bmaps.core.mapengine.overlay.MarkerSelection
import bes.max.bmaps.core.mapengine.graphics.MAX_QUADS
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.mirHitMarker
import bes.max.bmaps.core.mapengine.render.withBackground
import bes.max.bmaps.core.mapengine.render.withGeometry
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MapMarkerLayerTest {
    private val camera = MapCameraSnapshot(
        1, TilePyramid(ZoomRange(0, 0)), MapViewport(scale = 2.0), MapWindow(.25, .25, .75, .75),
        IntSize(100, 80), fitScale = 1.0, maxScale = 16.0,
    )
    private val pin = MapMarker("pin", MapPoint(.5, .5), "", Color.Green, "", MapMarkerAnchor.CENTER, gpu = true)

    @Test
    fun retainedQueryExaminesOnlyChangedIdsAndMatchesFreshLayerAcrossEditsAndCameraChanges() {
        val layer = MapMarkerLayer()
        val values = List(4096) { i ->
            pin.copy(id = "p$i", position = MapPoint((i % 64 + .5) / 64, (i / 64 + .5) / 64),
                zIndex = (i % 5).toFloat(), gpu = i % 3 != 0)
        }.associateBy { it.id }.toMutableMap()
        layer.apply(values.values.toList())
        fun compare(view: MapCameraSnapshot, mode: MapMarkerMode = MapMarkerMode.Hybrid, mir: Boolean = true): MarkerSelection {
            val fresh = MapMarkerLayer().apply { apply(values.values.toList()) }.query(view, mode, mir)
            val actual = layer.query(view, mode, mir)
            assertEquals(fresh.markers, actual.markers)
            assertEquals(fresh.stats(fresh.markers), actual.stats(actual.markers))
            return actual
        }
        val rotated = camera.copy(viewport = camera.viewport.copy(rotation = 32.0))
        val first = compare(rotated)
        assertTrue(first.examined > 1000)
        assertSame(first.markers, compare(rotated).markers)
        assertEquals(0, compare(rotated).examined)
        val edits = listOf(
            values.getValue("p0").copy(position = pin.position, zIndex = 99f),
            values.getValue("p2016").copy(position = MapPoint(.98, .98)),
            values.getValue("p2017").copy(color = Color.Transparent, gpu = true),
            values.getValue("p2018").copy(gpu = false, label = "live"),
        )
        layer.apply(edits.take(2), setOf("p2019"))
        layer.apply(edits.drop(2))
        values.remove("p2019")
        edits.forEach { values[it.id] = it }
        assertEquals(4, compare(rotated).examined)
        assertTrue(first.markers.any { it.id == "p2019" })
        layer.apply(removals = setOf("p0"))
        values.remove("p0")
        assertEquals(0, compare(rotated).examined)
        compare(camera)
        compare(camera, MapMarkerMode.Native)
        compare(camera, MapMarkerMode.Native, mir = false)
        compare(camera.copy(generation = 4, visibleWindow = MapWindow(.0, .0, .4, .4)))
    }

    @Test
    fun rotatedDenseInteriorPrunesRanksWithoutLosingVisibleCounts() {
        val layer = MapMarkerLayer()
        val crowd = List(30_000) { pin.copy(id = "p$it") }
        layer.apply(crowd)
        val rotated = camera.copy(viewport = camera.viewport.copy(rotation = 41.0))
        val result = layer.query(rotated, MapMarkerMode.Native, true)
        assertEquals(crowd.size, result.visible)
        assertEquals(crowd.takeLast(MAX_QUADS), result.markers)
        assertEquals(MAX_QUADS, result.examined)
    }

    @Test
    fun deltaMovesAcrossCellsRemovesAndPreservesUnchangedIdentity() {
        val layer = MapMarkerLayer()
        val outside = pin.copy(id = "moving", position = MapPoint(.99, .99))
        assertEquals(2, layer.apply(listOf(outside, pin)))
        val revision = layer.revision
        assertEquals(0, layer.apply(listOf(pin.copy())))
        assertEquals(revision, layer.revision)
        assertSame(pin, layer.query(camera, MapMarkerMode.Native, true).markers.single())
        assertFailsWith<IllegalArgumentException> { layer.apply(listOf(outside.copy(position = pin.position), pin.copy(zIndex = Float.NaN))) }
        assertEquals(revision, layer.revision)
        assertEquals(2, layer.apply(listOf(outside.copy(position = pin.position)), setOf(pin.id)))
        assertEquals(listOf("moving"), layer.query(camera, MapMarkerMode.Native, true).markers.map { it.id })
        assertEquals(1, layer.apply(removals = setOf("moving")))
        assertTrue(layer.query(camera, MapMarkerMode.Native, true).markers.isEmpty())
    }

    @Test
    fun labelUpdatePreservesDrawOrderForOverlappingEqualPriorityMarkers() {
        val layer = MapMarkerLayer()
        val top = pin.copy(id = "top")
        layer.apply(listOf(pin, top))
        layer.apply(listOf(pin.copy(label = "changed")))
        val selection = layer.query(camera, MapMarkerMode.Native, true)
        assertSame(top, mirHitMarker(camera, selection.markers, emptyMap(), Offset(50f, 40f)))
    }

    @Test
    fun fullLayerAcceptsReplacementAtCapacityAndRejectsOverflowAtomically() {
        val layer = MapMarkerLayer()
        val outside = pin.copy(position = MapPoint(.98, .98))
        layer.apply(List(100_000) { outside.copy(id = "outside-$it") })
        assertFailsWith<IllegalArgumentException> { layer.apply(listOf(pin)) }
        assertEquals(2, layer.apply(listOf(pin), setOf("outside-0")))
        val selection = layer.query(camera, MapMarkerMode.Native, true)
        assertSame(pin, selection.markers.single())
        assertEquals(100_000, selection.stats(selection.markers).loaded)
    }

    @Test
    fun tinyViewportAvoidsScanningNearbyDenseGroupInSameGridCell() {
        val layer = MapMarkerLayer()
        val nearby = pin.copy(position = MapPoint(.51, .51))
        layer.apply(List(10_000) { nearby.copy(id = "nearby-$it") } + pin)
        val narrow = camera.copy(visibleWindow = MapWindow(.4999, .4999, .5001, .5001))
        val selected = layer.query(narrow, MapMarkerMode.Native, true)
        assertSame(pin, selected.markers.single())
        assertTrue(selected.examined < 100)
    }

    @Test
    fun uniformEqualPriorityBulkQuerySkipsOlderRanksAcrossQuadrants() {
        val layer = MapMarkerLayer()
        val markers = List(100_000) { i ->
            val cell = i * 7919 % 100_000
            pin.copy(id = "p$i", position = MapPoint((cell % 400 + .5) / 400, (cell / 400 + .5) / 250))
        }
        layer.apply(markers)
        val whole = camera.copy(visibleWindow = MapWindow(-.01, -.01, 1.01, 1.01))
        val selected = layer.query(whole, MapMarkerMode.Native, true)
        assertEquals(markers.takeLast(MAX_QUADS), selected.markers)
        assertEquals(MapMarkerStats(100_000, 100_000, MAX_QUADS, 0, 100_000 - MAX_QUADS, false),
            selected.stats(selected.markers))
        assertTrue(selected.examined <= 45_000, "Examined ${selected.examined} of 100,000 visible records")
    }

    @Test
    fun hybridRankChangesRetainIndependentCutoffsAndExactVisibility() {
        val layer = MapMarkerLayer()
        val markers = List(MAX_QUADS * 3) { i ->
            pin.copy(id = "p$i", gpu = i % 2 == 0,
                position = MapPoint(if (i % 3 == 0) .35 else .65, .5),
                color = if (i % 5 == 0) Color.Transparent else Color.Green)
        }.toMutableList()
        fun checkSelection() {
            val visible = markers.filter { it.position.x <= .75 && (!it.gpu || it.color != Color.Transparent) }
            val ranked = visible.sortedBy { it.zIndex }
            val winners = (ranked.filter { it.gpu }.takeLast(MAX_QUADS) +
                ranked.filter { !it.gpu }.takeLast(MAX_QUADS)).toHashSet()
            val selected = layer.query(camera, MapMarkerMode.Hybrid, true)
            assertEquals(ranked.filter { it in winners }, selected.markers)
            assertEquals(visible.size, selected.visible)
        }
        layer.apply(markers)
        checkSelection()
        markers[1] = markers[1].copy(zIndex = 5f, gpu = true)
        markers[2] = markers[2].copy(zIndex = 4f, position = MapPoint(.98, .5))
        markers[markers.lastIndex] = markers.last().copy(gpu = true, color = Color.Transparent)
        layer.apply(listOf(markers[1], markers[2], markers.last()))
        checkSelection()
        layer.apply(removals = setOf(markers[1].id))
        val reinserted = markers.removeAt(1).copy(zIndex = 0f, gpu = false)
        markers.add(reinserted)
        layer.apply(listOf(reinserted))
        checkSelection()
    }

    @Test
    fun hybridAndReferenceFallbackUseOneOwnerPerVisibleRecord() {
        val layer = MapMarkerLayer()
        layer.apply(listOf(pin, pin.copy(id = "custom", gpu = false), pin.copy(id = "edge", position = MapPoint(.78, .5))))
        val hybrid = layer.query(camera, MapMarkerMode.Hybrid, true)
        assertEquals(setOf("pin", "edge"), hybrid.markers.filter { it.gpu }.map { it.id }.toSet())
        assertEquals("custom", hybrid.markers.single { !it.gpu }.id)
        for ((mode, mir) in listOf(MapMarkerMode.Compose to true, MapMarkerMode.Native to false)) {
            val selection = layer.query(camera, mode, mir)
            assertTrue(selection.markers.none { it.gpu })
            assertEquals(!mir, selection.stats(selection.markers).nativeFallback)
        }
    }

    @Test
    fun offsetArtworkEntersViewportFromOutsideItsAnchorCellAndLeavesOnPoseChange() {
        val layer = MapMarkerLayer()
        val image = checkNotNull(MapMarkerImage.rgba(1, 1, byteArrayOf(-1, -1, -1, -1)))
        val art = MapMarkerArtwork(image, sizePx = 24f, pose = MapMarkerPose(offsetX = -40f))
        val moved = pin.copy(position = MapPoint(.90, .5), artwork = art)
        layer.apply(List(128) { moved.copy(id = "art-$it") })
        val selected = layer.query(camera, MapMarkerMode.Native, true)
        assertEquals(128, selected.markers.size)
        val frame = MirGraphicsFrame(100, 80, emptyList()).withGeometry(camera, emptyList(), selected.markers)
        assertSame(image.pixels, frame.frame.draws.first().image)
        layer.apply(selected.markers.map { it.copy(artwork = art.copy(pose = MapMarkerPose(offsetX = 40f))) })
        assertTrue(layer.query(camera, MapMarkerMode.Native, true).markers.isEmpty())
    }

    @Test
    fun lastQuadrantWinsOnPriorityAndEqualPriorityUsesStableInsertionOrder() {
        val layer = MapMarkerLayer()
        val lateCell = pin.copy(id = "last-cell", position = MapPoint(.65, .65), zIndex = 100f)
        val earlyCell = pin.copy(position = MapPoint(.35, .35))
        layer.apply(listOf(lateCell) + List(MAX_QUADS) { earlyCell.copy(id = "early-$it") })
        fun ids() = layer.query(camera, MapMarkerMode.Native, true).markers.map { it.id }
        val high = ids()
        assertEquals(MAX_QUADS, high.size)
        assertEquals(lateCell.id, high.last())
        assertTrue("early-0" !in high)

        layer.apply(listOf(lateCell.copy(zIndex = 0f, label = "updated")))
        assertTrue(lateCell.id !in ids())
        layer.apply(removals = setOf(lateCell.id))
        layer.apply(listOf(lateCell.copy(zIndex = 0f)))
        assertEquals(lateCell.id, ids().last())
    }

    @Test
    fun hybridCapsAndRanksEachOwnerIndependentlyAndCountsPrunedCells() {
        val layer = MapMarkerLayer()
        val front = pin.copy(position = MapPoint(.35, .35), zIndex = 10f)
        val behind = pin.copy(position = MapPoint(.65, .65), zIndex = 1f)
        val crowd = List(MAX_QUADS * 2) { front.copy(id = "front-$it", gpu = it % 2 == 0) }
        val low = List(256) { behind.copy(id = "low-$it", gpu = it % 2 == 0) }
        layer.apply(crowd + low)
        fun select() = layer.query(camera, MapMarkerMode.Hybrid, true)
        val first = select()
        assertEquals(MapMarkerStats(crowd.size + low.size, crowd.size + low.size, MAX_QUADS, MAX_QUADS, low.size, false),
            first.stats(first.markers))
        assertEquals(crowd.size, first.examined)
        val card = low.last().copy(zIndex = 100f)
        val symbol = low.first().copy(zIndex = 90f)
        layer.apply(listOf(card, symbol))
        val raised = select()
        assertTrue(card in raised.markers && symbol in raised.markers)
        assertEquals(MAX_QUADS, raised.markers.count { it.gpu })
        assertEquals(MAX_QUADS, raised.markers.count { !it.gpu })
        layer.apply(removals = setOf(card.id, symbol.id))
        assertEquals(crowd.size, select().examined)
    }

    @Test
    fun nativeOverflowCountsOnlySubmittedPinsAndPickingUsesTheirStableKeys() {
        val layer = MapMarkerLayer()
        layer.apply(List(MAX_QUADS + 3) { pin.copy(id = "p$it", gpu = false) })
        val selection = layer.query(camera, MapMarkerMode.Native, true)
        assertEquals(MAX_QUADS, selection.markers.size)
        val frame = MirGraphicsFrame(100, 80, emptyList()).withBackground(Color.White)
        val overlays = frame.withGeometry(camera, emptyList(), selection.markers)
        assertTrue(overlays.markers.all { it.gpu })
        val stats = selection.stats(overlays.markers)
        assertEquals(MAX_QUADS + 3, stats.loaded)
        assertEquals(stats.loaded, stats.visible)
        assertEquals(MAX_QUADS - 1, stats.nativeDrawn)
        assertEquals(0, stats.composeMarkers)
        assertEquals(4, stats.overflow)
        assertEquals(overlays.markers.last().id, mirHitMarker(camera, overlays.markers, emptyMap(), Offset(50f, 40f))?.id)
        assertEquals(MAX_QUADS, overlays.frame.draws.size)
    }
}
