/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.mir.MirClusterNode
import kotlin.test.*

class MirLabCatalogTest {
    @Test fun allRecordsEnterClusteringBeforeTheDisplayLimit() {
        val scene = LabOptions(preset = MirLabPreset.CLUSTERS, density = MirLabDensity.N100K).liveScene()
        val points = scene.clusterCatalog()
        assertEquals(100_000, points.size)
        assertEquals(99_999L, points.last().id)
        val nodes = List(200) { n -> MirClusterNode(n.toLong(), n * 500L, .4, .5, 500, 20.0) }
        val visible = scene.clusterFrame(nodes, 160, null, emptyMap()) { key ->
            LongArray(500) { key * 500 + it }
        }
        assertEquals(160, visible.objects.size)
        assertEquals(100_000, visible.visibleCount)
        assertEquals(20_000, visible.omitted)
        assertEquals(80_000, visible.clusterCounts.values.sum())
        assertEquals(MapPoint(.4, .5), visible.objects.first().position)
        assertEquals(499, assertNotNull(visible.group(0)).ids.last())
    }

    @Test fun movingNavigatorDoesNotChangeClusterCountsOrLoseItsDisplaySlot() {
        val scene = LabOptions(preset = MirLabPreset.TRACK).liveScene()
        assertEquals(999, scene.clusterCatalog().size)
        assertTrue(scene.clusterCatalog().none { it.id == 0L })
        val frame = scene.clusterFrame(listOf(MirClusterNode(10, 1, .2, .5, 999, 13.0)),
            1, null, emptyMap()) { LongArray(999) { it + 1L } }
        val first = frame.withCursor(assertNotNull(scene.objectById(0, 0)))
        val next = frame.withCursor(assertNotNull(scene.objectById(0, 6_000)))
        assertEquals(1_000, next.visibleCount)
        assertEquals(999, next.clusterCounts[1])
        assertEquals(0, next.objects.first().id)
        assertNotEquals(first.objects.first().position, next.objects.first().position)
        assertNull(next.group(0))
    }

    @Test fun selectedSingletonIsAdmittedEvenWhenItSortsLast() {
        val scene = LabOptions().liveScene()
        val nodes = listOf(MirClusterNode(1, 11, .5, .5, 2, 4.0), MirClusterNode(2, 999, .6, .5, 1, .0))
        val frame = scene.clusterFrame(nodes, 1, 999, emptyMap()) { error("Unadmitted cluster") }
        assertEquals(999, frame.objects.single().id)
        assertEquals(2, frame.omitted)
        assertTrue(frame.clusterCounts.isEmpty())
    }

    @Test fun crowdedQueriesWidenBeforeApplyingTheDisplayLimit() {
        val scene = LabOptions(preset = MirLabPreset.CLUSTERS, density = MirLabDensity.N100K).liveScene()
        val (diameter, nodes) = adaptiveClusterQuery(140, 160, 1920, 2500, scene.objectCount) { px ->
            val count = if (px < 480) 400 else 100
            List(count) { n -> MirClusterNode(n.toLong(), n * (100000L / count), .4, .5, 100000 / count, 20.0) }
        }
        assertTrue(diameter >= 480)
        val frame = scene.clusterFrame(nodes, 160, null, emptyMap(), diameter) { key ->
            LongArray(1000) { key * 1000 + it }
        }
        assertEquals(0, frame.omitted)
        assertEquals(100000, frame.clusterCounts.values.sum())
        assertEquals(diameter, frame.group(0)?.separationPx)
    }

    @Test fun failedClusterQueriesReportFailureButDoNotSwallowCancellation() = kotlinx.coroutines.runBlocking {
        var failures = 0
        guardClusterSession({ failures++ }) { error("Unavailable") }
        assertEquals(1, failures)
        assertFailsWith<kotlinx.coroutines.CancellationException> {
            guardClusterSession({ failures++ }) { throw kotlinx.coroutines.CancellationException() }
        }
        assertEquals(1, failures)
    }

    @Test fun sparseViewportSplitsEvenWhenTheCatalogIsLarge() {
        val (diameter, nodes) = adaptiveClusterQuery(56, 160, 1920, 2500, 100000) { px ->
            if (px > 100) listOf(MirClusterNode(-1, 0, .4, .5, 2, 50.0))
            else listOf(MirClusterNode(0, 0, .35, .5, 1, .0), MirClusterNode(1, 1, .45, .5, 1, .0))
        }
        assertEquals(56, diameter)
        assertEquals(2, nodes.size)
    }
}
