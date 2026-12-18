/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MirLabObjectsTest {
    private val world = MapWindow(0.0, 0.0, 1.0, 1.0)
    private val size = IntSize(512, 512)

    private fun handles(position: (Int) -> MapPoint) =
        MirLabScene(7, MirLabPreset.EDITING, MirLabDensity.N100, List(100, position))

    @Test fun cappedPanOnlyReplacesPinsThatActuallyLeaveThePane() {
        val scene = MirLabScene(41, MirLabPreset.HYBRID_SELECTION, MirLabDensity.N1K)
        val pane = IntSize(1600, 900)
        var kept = emptySet<Int>()
        repeat(90) { frame ->
            val t = frame * 100L
            val window = MapWindow(.05 + frame * .002, .1, .7 + frame * .002, .9)
            val actual = scene.visibleObjects(window, pane, t, false, 160, kept)
            val ids = actual.objects.map { it.id }.toSet()
            assertEquals(160, ids.size)
            assertTrue(scene.query(window, t).filter { it.id in kept }.all { it.id in ids })
            kept = ids
        }
    }

    @Test fun stationaryCameraKeepsTheSameHybridPinsThroughoutTheAnimationCycle() {
        val scene = MirLabScene(41, MirLabPreset.HYBRID_SELECTION, MirLabDensity.N1K)
        val pane = IntSize(1920, 1200)
        val start = scene.visibleObjects(world, pane, 0, false, 160).objects
        val ids = start.map { it.id }
        assertEquals(160, ids.size)
        val changes = (1..240).sumOf { tick ->
            val current = scene.visibleObjects(world, pane, tick * 100L, false, 160).objects
            assertEquals(scene.objectById(current.first().id, tick * 100L), current.first())
            current.count { it.id !in ids }
        }
        assertEquals(0, changes, "Visible markers swapped during animation")
    }

    @Test fun nearbyHandlesGroupAcrossCellEdgesAndSeparateAtHigherZoom() {
        val scene = handles { MapPoint(if (it % 2 == 0) .49 else .51, .5) }
        val wide = scene.visibleObjects(world, size, 0, true, 100)
        assertEquals(listOf(0), wide.objects.map { it.id })
        assertEquals(mapOf(0 to 100), wide.clusterCounts)
        assertEquals(100, wide.visibleCount)
        assertEquals(0, wide.omitted)
        assertEquals(wide, scene.visibleObjects(MapWindow(.003, 0.0, 1.003, 1.0), size, 0, true, 100))

        val zoom = scene.visibleObjects(MapWindow(.45, .45, .55, .55), size, 0, true, 100)
        assertEquals(mapOf(0 to 50, 1 to 50), zoom.clusterCounts)
        assertEquals(listOf(0, 1), zoom.objects.map { it.id })
        val raw = scene.visibleObjects(world, size, 0, false, 100)
        assertEquals(scene.query(world, 0), raw.objects)
        assertTrue(raw.clusterCounts.isEmpty())
    }

    @Test fun aLimitedBudgetPrioritizesSeparatedRepresentativesAndAccountsForEveryMember() {
        val scene = handles { MapPoint(if (it < 80) .1 else if (it < 95) .5 else .9, .5) }
        val grouped = scene.visibleObjects(world, size, 0, true, 2)
        assertEquals(listOf(0, 80), grouped.objects.map { it.id })
        assertEquals(mapOf(0 to 80, 80 to 15), grouped.clusterCounts)
        assertEquals(5, grouped.omitted)
        val raw = scene.visibleObjects(world, size, 0, false, 2)
        assertEquals(listOf(0, 80), raw.objects.map { it.id })
        assertTrue(raw.clusterCounts.isEmpty())
        assertEquals(98, raw.omitted)
        val zero = scene.visibleObjects(world, size, 0, true, 0)
        assertEquals(100, zero.omitted)
        assertTrue(zero.objects.isEmpty())
    }

    @Test fun explicitWrappedWindowJoinsSeamNeighborsAndUsesHalfOpenEdges() {
        val scene = handles {
            MapPoint(when (it % 4) { 0 -> .995; 1 -> .005; 2 -> .2; else -> .5 }, .5)
        }
        val wrapped = scene.visibleObjects(MapWindow(.8, 0.0, .2, 1.0), size, 0, true, 100)
        assertEquals(50, wrapped.visibleCount)
        assertEquals(mapOf(0 to 50), wrapped.clusterCounts)
        val leftEdge = scene.visibleObjects(MapWindow(-.2, 0.0, .2, 1.0), size, 0, true, 100)
        assertEquals(25, leftEdge.visibleCount)
        assertEquals(mapOf(1 to 25), leftEdge.clusterCounts)
    }

    @Test fun stressViewportUsesAnimatedQueryAndReportsUnclusteredDensityExactly() {
        val scene = MirLabScene(41, MirLabPreset.ANIMATED_CARDS, MirLabDensity.N100K)
        val window = MapWindow(.42, .6, .48, .71)
        val visible = scene.query(window, 8_000)
        val result = scene.visibleObjects(window, IntSize(512, 240), 8_000, false, 25)
        assertTrue(visible.size > 25)
        assertEquals(visible.size, result.visibleCount)
        assertEquals(25, result.objects.size)
        assertEquals(visible.size - 25, result.omitted)
        assertTrue(visible.containsAll(result.objects))
        assertEquals(result, scene.visibleObjects(window, IntSize(512, 240), 8_000, false, 25))
    }
}
