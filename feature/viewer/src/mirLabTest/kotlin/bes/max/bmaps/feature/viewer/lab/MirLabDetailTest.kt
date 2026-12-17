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
import bes.max.mir.*
import kotlin.test.*

class MirLabDetailTest {
    @Test fun smallCoincidentGroupOpensSpiderButLargeGroupKeepsEveryMemberInAList() {
        val group = LabGroup(listOf(88, 128, 132), MapPoint(.98, .97), 0f)
        fun expand(g: LabGroup, mode: ClusterExpansionMode) =
            g.expansion(mode, MapWindow(0.0, 0.0, 1.0, 1.0), IntSize(900, 600), 2f, 4.0, 4.0)
        val spider = assertIs<ClusterExpansion.Spider>(expand(group, ClusterExpansionMode.AUTO))
        assertEquals(3, spider.positions.size)
        assertTrue(spider.positions.all { it.x in 56.0..844.0 && it.y in 56.0..544.0 })
        assertIs<ClusterExpansion.ListMembers>(expand(group, ClusterExpansionMode.LIST))
        assertIs<ClusterExpansion.ListMembers>(expand(group.copy(ids = (1..80).toList()), ClusterExpansionMode.AUTO))
    }

    @Test fun automaticDetailPreservesSpecialObjectsAndManualDetailCanSimplifyPhotos() {
        val scene = LabOptions().liveScene()
        val point = assertNotNull(scene.objectById(999, 0))
        val photo = assertNotNull(scene.objectById(1, 0))
        assertEquals("dot", point.detailIcon(ClusterLod.DOT, automatic = true))
        assertNull(photo.detailIcon(ClusterLod.DOT, automatic = true))
        assertEquals("pin", photo.detailIcon(ClusterLod.ICON, automatic = false))
        assertNull(photo.detailIcon(ClusterLod.DETAIL, automatic = false))
        assertNull(point.copy(kind = MirLabKind.TRACK_CURSOR).detailIcon(ClusterLod.DOT, automatic = false))
    }

    @Test fun splitChildrenBeginAtTheOldCentroidAndCarryTheirOwnIds() {
        val scene = LabOptions().liveScene()
        val a = requireNotNull(scene.objectById(10, 0))
        val b = requireNotNull(scene.objectById(11, 0))
        val group = LabGroup(listOf(10, 11), MapPoint(.5, .5), 10f, key = -12)
        val old = MirLabVisible(listOf(a.copy(position = group.center)), mapOf(10 to 2), 2, 0, mapOf(10 to group))
        val current = MirLabVisible(listOf(a, b), emptyMap(), 2, 0)
        val origins = current.originsFrom(old)
        assertEquals(setOf(10L, 11L), origins.keys)
        assertEquals(ClusterPoint(.5, .5), origins[11L])
    }

    @Test fun firstSplitFrameUsesTheOriginAndDoesNotMutateTheRealCoordinates() {
        val scene = LabOptions().liveScene()
        val point = requireNotNull(scene.objectById(12, 0))
        val current = MirLabVisible(listOf(point), emptyMap(), 1, 0)
        val parent = ClusterPoint(.25, .75)
        val start = current.posed(emptyMap(), mapOf(12L to parent))
        assertEquals(MapPoint(.25, .75), start.objects.single().position)
        assertSame(point, current.objects.single())
        assertEquals(12, start.objects.single().id)
        assertEquals(current, current.posed(emptyMap(), emptyMap()))
    }
}
