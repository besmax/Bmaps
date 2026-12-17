/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ClusterTransitionTest {
    private val hub = ClusterPoint(100.0, 120.0)
    private val left = ClusterPoint(20.0, 40.0)
    private val right = ClusterPoint(180.0, 200.0)
    private val group = mapOf("group" to ClusterPose(hub))
    private val members = mapOf("a" to ClusterPose(left), "b" to ClusterPose(right))
    private val parents = mapOf("a" to hub, "b" to hub)
    private val transition = ClusterTransition<String>(durationMillis = 200L)

    @Test
    fun splitAndMergeKeepParentAndChildrenUntilTheirOwnDeadline() {
        transition.retarget(group, 0)
        assertFalse(transition.isRunning)
        assertEquals(group, transition.sample(0))
        transition.retarget(members, 10, origins = parents)
        assertTrue(transition.isRunning)
        assertEquals(ClusterPose(hub, 0.0, 0.0), transition.sample(10)["a"])
        val split = transition.sample(110)
        assertEquals(ClusterPose(ClusterPoint(60.0, 80.0), .5, .5), split["a"])
        assertEquals(ClusterPose(ClusterPoint(140.0, 160.0), .5, .5), split["b"])
        assertEquals(ClusterPose(hub, .5, .5), split["group"])
        assertEquals(members, transition.sample(210))
        assertFalse(transition.isRunning)

        transition.retarget(group, 220, origins = mapOf("group" to hub), exits = parents)
        assertEquals(split, transition.sample(320))
        val settled = transition.sample(420)
        assertEquals(group, settled)
        assertFalse(transition.isRunning)
        assertSame(settled, transition.sample(500))
    }

    @Test
    fun reverseTwiceWithoutSnappingOrDuplicatingTheSameKey() {
        transition.retarget(group, 0)
        transition.retarget(members, 5, origins = parents)
        val entering = transition.sample(85)
        transition.retarget(group, 85, exits = parents)
        assertEquals(entering, transition.sample(85))
        val reversing = transition.sample(135)
        assertTrue(reversing.getValue("a").scale < entering.getValue("a").scale)
        assertTrue(reversing.getValue("group").opacity > entering.getValue("group").opacity)
        transition.retarget(members, 135, origins = parents)
        assertEquals(reversing, transition.sample(135))
        assertEquals(members, transition.sample(335))
        assertFalse(transition.isRunning)
    }

    @Test
    fun interruptionsSampleAtCommandTimeAndStaleTicksCannotRewind() {
        transition.retarget(group, 0)
        transition.retarget(mapOf("group" to ClusterPose(left)), 0)
        transition.retarget(mapOf("group" to ClusterPose(right)), 100)
        val mid = mapOf("group" to ClusterPose(ClusterPoint(60.0, 80.0)))
        assertEquals(mid, transition.sample(100))
        val moving = transition.sample(150)
        assertEquals(moving, transition.sample(105))
        transition.retarget(group, 120)
        assertEquals(moving, transition.sample(150))
        assertEquals(group, transition.sample(350))
    }

    @Test
    fun repeatedTargetsAndUnrelatedChangesCannotPostponeExitsOrUnchangedMotion() {
        transition.retarget(group, 0)
        transition.retarget(members, 10, origins = parents)
        transition.retarget(members, 50, origins = parents)
        val next = members + ("b" to ClusterPose(hub, 2.0, .8))
        transition.retarget(next, 100)
        val originalDeadline = transition.sample(210)
        assertEquals(setOf("a", "b"), originalDeadline.keys)
        assertEquals(members["a"], originalDeadline["a"])
        assertTrue(transition.isRunning)
        assertEquals(next, transition.sample(300))
        assertFalse(transition.isRunning)
    }

    @Test
    fun callerMutationCannotChangeSnapshotsAndReducedMotionDropsDeparturesImmediately() {
        transition.retarget(group, 0)
        val targets = members.toMutableMap()
        val origins = parents.toMutableMap()
        transition.retarget(targets, 1, origins)
        targets.clear()
        origins.clear()
        val frame = transition.sample(101)
        assertEquals(ClusterPose(ClusterPoint(60.0, 80.0), .5, .5), frame["a"])
        transition.retarget(members, 101, reducedMotion = true)
        assertEquals(members, transition.sample(101))
        assertFalse(transition.isRunning)
        assertEquals(3, frame.size)
        val instant = ClusterTransition<String>(0)
        instant.retarget(members, 100, parents)
        instant.retarget(emptyMap(), 110, exits = parents)
        assertTrue(instant.sample(110).isEmpty())
        assertFalse(instant.isRunning)
    }

    @Test
    fun detailChangesCanCrossfadeIndependentArtworkAtTheSameAnchor() {
        val states = ClusterTransition<Pair<Int, ClusterLod>>(100)
        val icon = 1 to ClusterLod.ICON
        val detail = 1 to ClusterLod.DETAIL
        states.retarget(mapOf(icon to ClusterPose(hub)), 0)
        states.retarget(mapOf(detail to ClusterPose(hub, 2.0)), 1, origins = mapOf(detail to hub))
        val mid = states.sample(51)
        assertEquals(1.0, mid.values.sumOf { it.opacity })
        assertEquals(1.0, mid.getValue(detail).scale)
        assertTrue(mid.values.all { it.point == hub })
        assertEquals(setOf(detail), states.sample(101).keys)
    }

    @Test
    fun finiteExtremesAndSignedClockBoundariesDoNotOverflow() {
        assertFailsWith<IllegalArgumentException> { ClusterPose(hub, -1.0) }
        assertFailsWith<IllegalArgumentException> { ClusterPose(hub, opacity = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { ClusterTransition<Int>(-1) }
        val start = mapOf("a" to ClusterPose(ClusterPoint(-Double.MAX_VALUE, 0.0)))
        val end = mapOf("a" to ClusterPose(ClusterPoint(Double.MAX_VALUE, 0.0)))
        transition.retarget(start, Long.MIN_VALUE)
        transition.retarget(end, Long.MIN_VALUE)
        assertEquals(0.0, transition.sample(Long.MIN_VALUE + 100).getValue("a").point.x)
        assertEquals(end, transition.sample(Long.MAX_VALUE - 10))
        transition.retarget(group, Long.MAX_VALUE - 10)
        assertEquals(group, transition.sample(Long.MAX_VALUE))
        assertFalse(transition.isRunning)
    }

    @Test
    fun rapidZoomCanDiscardRetiredKeysWithoutDisablingSplitMotion() {
        transition.retarget(group, 0)
        transition.retarget(members, 10, parents, animateExits = false)
        val split = transition.sample(60)
        assertEquals(members.keys, split.keys)
        assertTrue(split.getValue("a").point.x in 21.0..99.0)
        transition.retarget(group, 60, animateExits = false)
        assertEquals(group, transition.sample(60))
        assertFalse(transition.isRunning)
    }
}
