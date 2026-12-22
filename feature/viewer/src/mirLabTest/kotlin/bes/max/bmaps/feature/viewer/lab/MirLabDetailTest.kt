/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.*
import bes.max.mir.*
import kotlin.test.*

class MirLabDetailTest {
    private val a = MirLabObject(10, MapPoint(.2, .5), MirLabKind.POINT, 0.0, null, null)
    private val b = a.copy(id = 11, position = MapPoint(.8, .5))
    private val group = LabGroup(listOf(10, 11), MapPoint(.5, .5), 10f, key = -12)
    private val grouped = MirLabVisible(listOf(a.copy(position = group.center)), mapOf(10 to 2), 2, 0, mapOf(10 to group))
    private val singles = MirLabVisible(listOf(a, b), emptyMap(), 2, 0)
    private val detail = LabDetail(ClusterLod.DETAIL, automatic = true)

    @Test fun splitMergeAndReversalFollowSampledChildrenWithOneCurrentHitPerId() {
        val motion = LabMarkerMotion()
        val targets = LabClusterTargets()
        motion.retarget(grouped, detail, 0)
        motion.retarget(singles, detail, 10)
        assertEquals(group.center, motion.sample(10).getValue(11).position)
        val split = motion.sample(130)
        assertEquals(.35, split.getValue(10).position.x, 1e-8)
        assertEquals(.65, split.getValue(11).position.x, 1e-8)
        motion.retarget(grouped, detail, 130)
        targets.publish(grouped)
        assertEquals(group, targets.group(10))
        assertEquals(split.getValue(10).position, motion.sample(130).getValue(10).position)
        val merging = motion.sample(250)
        assertEquals(setOf(10), merging.keys)
        assertEquals(.425, merging.getValue(10).position.x, 1e-8)
        motion.retarget(singles, detail, 250)
        targets.publish(singles)
        assertNull(targets.group(10))
        val reversed = motion.sample(250)
        assertEquals(merging.getValue(10).position, reversed.getValue(10).position)
        assertEquals(.575, reversed.getValue(11).position.x, 1e-8)
        assertTrue(motion.sample(490).isEmpty())
        assertFalse(motion.isRunning)
        assertEquals(MapPoint(.8, .5), b.position)
    }

    @Test fun lodRetargetLeavesCustomCardsAndCursorAloneAndReducedMotionFinishesImmediately() {
        val special = singles.copy(objects = listOf(a, b.copy(kind = MirLabKind.CARD),
            a.copy(id = 12, kind = MirLabKind.TRACK_CURSOR)))
        val motion = LabMarkerMotion()
        val dot = LabDetail(ClusterLod.DOT, automatic = true)
        motion.retarget(special, dot, 0)
        motion.retarget(special, detail, 10)
        val middle = motion.sample(130)
        assertEquals(setOf(a.id), middle.keys)
        assertTrue(middle.getValue(a.id).scale in 0.51f..0.99f)
        assertTrue(middle.getValue(a.id).opacity < 1f)
        motion.retarget(special, dot, 130)
        assertTrue(motion.sample(180).getValue(a.id).opacity < 1f)
        motion.retarget(special, detail, 185, reducedMotion = true)
        assertTrue(motion.sample(185).isEmpty())
        assertFalse(motion.isRunning)
        motion.retarget(grouped, detail, 200, reducedMotion = true)
        assertTrue(motion.sample(200).isEmpty())
        assertFalse(motion.isRunning)
    }

    @Test fun publisherAppliesOnlyCurrentPosesAndRestoresSelectionWithoutRetiringTheRealAnchor() {
        val style = LabLayerMarkerStyle(MirLabNativeArt(emptyList()), 1f)
        val markers = listOf(style.marker(a, null, MapMarkerMode.Hybrid),
            style.marker(b.copy(kind = MirLabKind.CARD), null, MapMarkerMode.Hybrid))
        val drawn = mutableMapOf<String, MapMarker>()
        val publisher = LabLayerMarkerPublisher { changed, removed ->
            assertEquals(changed.size, changed.distinctBy { it.id }.size)
            removed.forEach(drawn::remove)
            changed.associateByTo(drawn) { it.id }
        }
        val motion = LabMarkerMotion()
        motion.retarget(grouped, detail, 0)
        motion.retarget(singles, detail, 10)
        val poses = motion.sample(130)
        publisher.publish(markers, null, poses)
        assertEquals(poses.getValue(10).position, drawn.getValue("10").position)
        assertEquals(poses.getValue(11).position, drawn.getValue("11").position)
        assertFalse(drawn.getValue("11").gpu)
        publisher.publish(markers, 10, poses)
        assertFalse(drawn.getValue("10").gpu)
        assertEquals(a.position, drawn.getValue("10").position)
        publisher.publish(markers, null, motion.sample(250))
        assertEquals(markers, drawn.values.toList())
        val badge = style.marker(a.copy(position = group.center), 2, MapMarkerMode.Hybrid)
        publisher.publish(listOf(badge), null, emptyMap())
        assertEquals(listOf(badge), drawn.values.toList())
        assertFalse(publisher.contains(11))
    }

    @Test fun bulkLodKeepsHighPriorityShowcaseMarkersAndAnimatesNewlyVisibleIds() {
        val scene = LabOptions(density = MirLabDensity.N100K).liveScene()
        val world = MapWindow(0.0, 0.0, 1.0, 1.0)
        val all = MirLabVisible(scene.query(world, 0), emptyMap(), scene.objectCount, 0)
        val sample = all.bulkMotionFrame(world)
        assertEquals(10_000, sample.objects.size)
        assertEquals(10_000, sample.objects.distinctBy { it.id }.size)
        assertTrue(sample.objects.map { it.id }.containsAll((0..8).toList()))
        val motion = LabMarkerMotion()
        motion.retarget(all.bulkMotionFrame(null), detail, 0, bulk = true)
        motion.retarget(sample, LabDetail(ClusterLod.DOT, automatic = false), 1, bulk = true)
        assertEquals(10_000, motion.sample(121).size)
        assertTrue(motion.sample(241).isEmpty())
    }

    @Test fun nativeMotionKeepsItsOwnTextureRotationAndOffsetDuringDetailChanges() {
        val style = LabLayerMarkerStyle(MirLabNativeArt(emptyList()), 1f)
        val marker = style.marker(a.copy(kind = MirLabKind.HYBRID), null, MapMarkerMode.Hybrid,
            MirLabMotionPreset.ORBIT, elapsed = 720)
        val original = assertNotNull(marker.artwork)
        var drawn = marker
        val publisher = LabLayerMarkerPublisher { changed, _ -> drawn = changed.single() }
        val pose = LabMarkerPose(group.center, .6f, .8f)
        val base = listOf(marker)
        publisher.publish(base, null, mapOf(a.id to pose))
        val animated = assertNotNull(drawn.artwork)
        assertSame(original.image, animated.image)
        assertEquals(original.pose.copy(scale = original.pose.scale * pose.scale), animated.pose)
        assertEquals(group.center, drawn.position)
        publisher.publish(base, null)
        assertSame(marker, drawn)
    }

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

    @Test fun persistentBadgeAndUnrelatedCullingNeedNoFrames() {
        val motion = LabMarkerMotion()
        motion.retarget(grouped.copy(objects = grouped.objects + a.copy(id = 12)), detail, 0)
        motion.retarget(grouped, detail, 1)
        assertFalse(motion.isRunning)
    }
}
