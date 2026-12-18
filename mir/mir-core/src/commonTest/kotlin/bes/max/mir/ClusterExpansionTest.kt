/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClusterExpansionTest {
    private val center = ClusterPoint(180.0, 240.0)
    private val automatic = ClusterExpansionPolicy()

    @Test
    fun automaticZoomCrossesTheInclusiveGroupingCutoffAndHonorsBothLimits() {
        val policy = ClusterExpansionPolicy(minSpacingPx = 40.0, minZoomFactor = 1.5, splitThresholdPx = 64.0)
        val ordinary = assertIs<ClusterExpansion.Zoom>(policy.plan(center, 100_000, 60.0, 2.0, 12.0, 360.0, 480.0))
        assertEquals(3.0, ordinary.scale)
        val limited = assertIs<ClusterExpansion.Zoom>(policy.plan(center, 3, 11.0, 2.0, 12.0, 360.0, 480.0))
        assertEquals(12.0, limited.scale)
        assertIs<ClusterExpansion.Spider>(policy.plan(center, 3, 16.0, 2.0, 8.0, 360.0, 480.0))
        assertIs<ClusterExpansion.Spider>(policy.plan(center, 3, 0.0, 1.0, Double.MAX_VALUE, 360.0, 480.0))
    }

    @Test
    fun explicitModesNeverForceAnUnreachableZoomOrDropExcessMembers() {
        val list = ClusterExpansion.ListMembers
        fun plan(mode: ClusterExpansionMode, count: Int, maximum: Double) =
            ClusterExpansionPolicy(mode, maxSpiderItems = 3).plan(center, count, 25.0, 2.0, maximum, 360.0, 480.0)
        assertEquals(list, plan(ClusterExpansionMode.LIST, 2, 20.0))
        assertEquals(list, plan(ClusterExpansionMode.ZOOM, 2, 2.0))
        assertEquals(list, plan(ClusterExpansionMode.ZOOM, 2, 4.0))
        assertIs<ClusterExpansion.Spider>(plan(ClusterExpansionMode.SPIDER, 3, 20.0))
        assertEquals(list, plan(ClusterExpansionMode.SPIDER, 4, 20.0))
        assertEquals(list, plan(ClusterExpansionMode.AUTO, Int.MAX_VALUE, 2.0))
        assertIs<ClusterExpansion.Zoom>(plan(ClusterExpansionMode.AUTO, Int.MAX_VALUE, 20.0))
    }

    @Test
    fun overlappingMembersStayInBoundsAndHaveSeparateHitsAtEveryEdge() {
        val width = 300.0
        val height = 280.0
        for (x in listOf(0.0, width / 2, width)) for (y in listOf(0.0, height / 2, height)) {
            val anchor = ClusterPoint(x, y)
            for (count in 2..12) {
                val plan = automatic.plan(anchor, count, 0.0, 10.0, 10.0, width, height)
                assertEquals(plan, automatic.plan(anchor, count, 0.0, 10.0, 10.0, width, height))
                val spider = assertIs<ClusterExpansion.Spider>(plan)
                assertEquals(count, spider.positions.size)
                for ((i, point) in spider.positions.withIndex()) {
                    assertTrue(point.x in 28.0..width - 28.0 && point.y in 28.0..height - 28.0)
                    assertEquals(i, spider.hitTest(point, 28.0))
                    for (other in spider.positions.take(i)) {
                        assertTrue(hypot(point.x - other.x, point.y - other.y) >= 56.0 - 1e-8)
                    }
                }
            }
        }
    }

    @Test
    fun narrowPanesCanUseAnExactRowButNeverCollapseAdjacentHitDiscs() {
        val row = assertIs<ClusterExpansion.Spider>(
            automatic.plan(ClusterPoint(1.0, 1.0), 3, 0.0, 1.0, 1.0, 168.0, 56.0),
        )
        assertEquals(listOf(28.0, 84.0, 140.0), row.positions.map { it.x })
        assertEquals(0, row.hitTest(ClusterPoint(56.0, 28.0), 28.0))
        assertEquals(1, row.hitTest(ClusterPoint(70.0, 28.0), 50.0))
        assertNull(row.hitTest(ClusterPoint(28.0, 57.0), 28.0))
        assertNull(row.hitTest(row.positions.first(), Double.NaN))
        assertNull(row.hitTest(row.positions.first(), -1.0))
        assertEquals(ClusterExpansion.ListMembers, automatic.plan(center, 3, 0.0, 1.0, 1.0, 167.0, 56.0))
    }

    @Test
    fun malformedInputsNeverProduceCoordinatesOrUnboundedAllocation() {
        assertFailsWith<IllegalArgumentException> { ClusterExpansionPolicy(minSpacingPx = 0.0) }
        assertFailsWith<IllegalArgumentException> { ClusterExpansionPolicy(edgePaddingPx = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { ClusterExpansionPolicy(minZoomFactor = 1.0) }
        assertFailsWith<IllegalArgumentException> { ClusterExpansionPolicy(maxSpiderItems = Int.MAX_VALUE) }
        assertFailsWith<IllegalArgumentException> { ClusterPoint(Double.NaN, 1.0) }
        val list = ClusterExpansion.ListMembers
        assertEquals(list, automatic.plan(center, 1, 0.0, 1.0, 2.0, 400.0, 500.0))
        assertEquals(list, automatic.plan(center, 2, -1.0, 1.0, 2.0, 400.0, 500.0))
        assertEquals(list, automatic.plan(center, 2, 0.0, 0.0, 2.0, 400.0, 500.0))
        assertEquals(list, automatic.plan(center, 2, 0.0, 1.0, Double.NaN, 400.0, 500.0))
        assertEquals(list, automatic.plan(center, 2, 0.0, 1.0, 2.0, 400.0, Double.POSITIVE_INFINITY))
    }
}
