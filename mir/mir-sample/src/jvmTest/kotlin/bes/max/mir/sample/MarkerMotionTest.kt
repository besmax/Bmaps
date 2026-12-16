/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkerMotionTest {
    private val start = 9_000_000_000_000_000L
    private val duration = 400_000_000L
    private val hidden = MarkerPose(20f, 100f, 0f, 0f, 0f)
    private val shown = MarkerPose(180f, 20f, 2f, 1f, 160f)

    @Test
    fun samplesAllChannelsWithSmoothstepAndHoldsEndpoints() {
        val motion = MarkerMotion(hidden)
        assertEquals(hidden, motion.pose(start))
        motion.retarget(shown, start, duration)

        assertEquals(hidden, motion.pose(start - 1))
        assertEquals(hidden, motion.pose(start))
        assertEquals(MarkerPose(45f, 87.5f, 0.3125f, 0.15625f, 25f), motion.pose(start + duration / 4))
        assertEquals(MarkerPose(100f, 60f, 1f, 0.5f, 80f), motion.pose(start + duration / 2))
        assertEquals(shown, motion.pose(start + duration))
        assertEquals(shown, motion.pose(start + duration * 3))
    }

    @Test
    fun reversalStartsAtTheInterruptionTimeEvenBetweenFrames() {
        val motion = MarkerMotion(hidden)
        motion.retarget(shown, start, duration)
        motion.pose(start + duration / 4)
        val reverse = start + duration / 2
        motion.retarget(hidden, reverse, duration)
        assertEquals(MarkerPose(100f, 60f, 1f, 0.5f, 80f), motion.pose(reverse))

        val resume = reverse + duration / 2
        val interrupted = MarkerPose(60f, 80f, 0.5f, 0.25f, 40f)
        assertEquals(interrupted, motion.pose(resume))
        motion.retarget(shown, resume, duration / 2)
        assertEquals(interrupted, motion.pose(resume))
        assertEquals(MarkerPose(120f, 50f, 1.25f, 0.625f, 100f), motion.pose(resume + duration / 4))
        assertEquals(shown, motion.pose(resume + duration / 2))
    }

    @Test
    fun bottomCenterStaysFixedThroughScaleAndRotation() {
        val motion = MarkerMotion(MarkerPose(50f, 80f, 1f, 1f, 0f))
        motion.retarget(MarkerPose(50f, 80f, 3f, 1f, 180f), start, duration)
        for (frame in 0..16) {
            val pose = motion.pose(start + frame * duration / 16)
            assertEquals(50f, pose.x)
            assertEquals(80f, pose.y)
            assertTrue(pose.hitTest(50f, 80f, 10f, 30f))
        }
        val upright = motion.pose(start)
        assertTrue(upright.hitTest(45f, 50f, 10f, 30f))
        assertFalse(upright.hitTest(50f, 81f, 10f, 30f))
        val sideways = motion.pose(start + duration / 2)
        assertTrue(sideways.hitTest(109f, 89f, 10f, 30f))
        assertFalse(sideways.hitTest(111f, 80f, 10f, 30f))
        assertFalse(sideways.hitTest(70f, 91f, 10f, 30f))
        assertFalse(sideways.hitTest(49f, 80f, 10f, 30f))
    }

    @Test
    fun picksTheDrawnPoseEvenAfterTheMotionAdvances() {
        val motion = MarkerMotion(MarkerPose(0f, 100f, 1f, 1f, 0f))
        motion.retarget(MarkerPose(200f, 100f, 1f, 0f, 90f), start, duration)
        val drawn = motion.pose(start + duration / 2)
        val faded = motion.pose(start + duration)
        assertTrue(drawn.hitTest(120f, 80f, 10f, 30f))
        assertFalse(drawn.hitTest(100f, 80f, 10f, 30f))
        assertFalse(drawn.hitTest(0f, 90f, 10f, 30f))
        assertFalse(drawn.hitTest(210f, 100f, 10f, 30f))
        assertFalse(faded.hitTest(210f, 100f, 10f, 30f))
        assertFalse(shown.copy(scale = 0f).hitTest(180f, 20f, 10f, 30f))
        assertFalse(shown.hitTest(180f, 20f, 0f, 30f))
        assertFalse(shown.hitTest(180f, 20f, 10f, 0f))
    }

    @Test
    fun zeroDurationReplacesAnActiveTransitionImmediately() {
        val motion = MarkerMotion(hidden)
        motion.retarget(shown, start, duration)
        val replacement = shown.copy(degrees = -90f)
        motion.retarget(replacement, start + 1, 0L)
        assertEquals(replacement, motion.pose(start + 1))
        assertFailsWith<IllegalArgumentException> { motion.retarget(hidden, start + 2, -1L) }
        assertEquals(replacement, motion.pose(start + duration))
    }

    @Test
    fun rejectsNonFiniteHitInputs() {
        val pose = MarkerPose(1f, 1f, 1f, 1f, 0f)
        for (invalid in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertFalse(pose.copy(opacity = invalid).hitTest(1f, 1f, 4f, 4f))
            assertFalse(pose.copy(scale = invalid).hitTest(1f, 1f, 4f, 4f))
            assertFalse(pose.hitTest(1f, 1f, invalid, 4f))
            assertFalse(pose.hitTest(1f, 1f, 4f, invalid))
        }
    }
}
