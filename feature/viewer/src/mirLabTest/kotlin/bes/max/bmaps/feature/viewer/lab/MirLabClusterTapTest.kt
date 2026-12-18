/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.*
import kotlin.test.*

class MirLabClusterTapTest {
    private val world = MapWindow(0.0, 0.0, 1.0, 1.0)
    private val pane = IntSize(512, 512)
    private fun scene(offset: Double) = MirLabScene(7, MirLabPreset.EDITING, MirLabDensity.N100,
        List(100) { MapPoint(.3 + (it % 2) * offset, .6) })

    @Test fun retainedTapUsesCurrentMembersWhenTheSameAnchorSplitsFromFourToTwo() {
        val catalog = LabOptions().liveScene()
        val point = assertNotNull(catalog.objectById(198, 0)).position
        fun frame(width: Double): MirLabVisible {
            val window = MapWindow(point.x - .077, point.y - .060, point.x - .077 + 1920 / width,
                point.y - .060 + 1248 / width)
            return catalog.visibleObjects(window, IntSize(1920, 1248), 0, true, 160, separationPx = 140)
        }
        val selection = LabClusterTargets()
        val tap = { selection.group(198)?.ids }
        selection.publish(frame(5_800.0))
        assertEquals(listOf(198, 663, 808, 957), tap())
        val zoomed = frame(15_000.0)
        selection.publish(zoomed)
        assertEquals(2, zoomed.clusterCounts[198])
        assertEquals(listOf(198, 663), tap())
        selection.publish(frame(24_000.0))
        assertNull(tap())
    }

    @Test fun largeBadgeTargetsRespectScreenDensityAndMaximumZoomAlwaysListsMembers() {
        val catalog = scene(.1)
        val visible = catalog.visibleObjects(world, pane, 0, true, 160, separationPx = 128)
        val group = assertNotNull(visible.group(0))
        assertEquals(100, group.ids.size)
        val target = assertNotNull(group.focus(1.0, 12.0))
        assertTrue(.1 * pane.width * target.scale > 128)
        assertNull(LabGroup(group.ids, group.center, 500f).focus(12.0, 12.0))
    }

    @Test fun tappingANumberTargetsASplittingScaleAndTappingASinglePinHasNoClusterAction() {
        val catalog = scene(.015)
        val visible = catalog.visibleObjects(world, pane, 0, true, 160)
        val group = assertNotNull(visible.group(0))
        assertEquals((0..99).toList(), group.ids)
        val target = assertNotNull(group.focus(1.0, 12.0))
        assertEquals(MapPoint(.3, .6), target.center)
        assertTrue(target.scale in 4.17..12.0)
        val half = .5 / target.scale
        val focused = MapWindow(.3 - half, .6 - half, .3 + half, .6 + half)
        assertEquals(2, catalog.visibleObjects(focused, pane, 0, true, 160).objects.size)
        assertNull(catalog.visibleObjects(world, pane, 0, false, 160).group(0))
    }

    @Test fun coincidentOrZoomLimitedGroupsKeepTheMemberListAndSelectionSeparatesOnePin() {
        for (offset in listOf(0.0, .002)) {
            val catalog = scene(offset)
            val group = assertNotNull(catalog.visibleObjects(world, pane, 0, true, 160).group(0))
            assertNull(group.focus(1.0, 12.0))
            assertEquals(100, group.ids.distinct().size)
            val selected = catalog.visibleObjects(world, pane, 0, true, 160, selectedId = 32)
            assertTrue(selected.objects.any { it.id == 32 })
            assertNull(selected.group(32))
            assertEquals(99, selected.group(0)?.ids?.size)
        }
    }
}
