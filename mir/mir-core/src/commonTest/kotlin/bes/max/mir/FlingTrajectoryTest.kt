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
import kotlin.test.assertTrue

class FlingTrajectoryTest {
    @Test fun shorterPrecisionMovesAndLongerThrowsAtHonorDensity() {
        for ((speed, expected) in listOf(400 to 18, 1000 to 75, 2000 to 299, 4000 to 1188)) {
            val motion = FlingTrajectory(speed / 2.5)
            assertEquals(expected.toDouble(), motion.distanceAt(3.0) * 2.5, maxOf(8.0, expected * 0.05))
        }
    }

    @Test fun startsAtReleaseSpeedAndSettlesWithoutReversingOrOvershooting() {
        for (speed in listOf(0.0, 10.0, 800.0, 1600.0, 6000.0)) {
            val motion = FlingTrajectory(speed)
            assertEquals(0.0, motion.distanceAt(0.0))
            assertEquals(speed, motion.distanceAt(0.000001) / 0.000001, 0.02)
            assertTrue(motion.durationSeconds in 0.0..2.0)
            val end = motion.distanceAt(motion.durationSeconds)
            assertEquals(end, motion.distanceAt(30.0))
            for (hz in listOf(60, 90, 120, 144)) {
                var previous = 0.0
                var delta = Double.POSITIVE_INFINITY
                for (i in 1..2 * hz) {
                    val current = motion.distanceAt(i.toDouble() / hz)
                    assertTrue(current in previous..end)
                    assertTrue(current - previous <= delta + 1e-8)
                    delta = current - previous
                    previous = current
                }
                assertEquals(end, previous)
            }
        }
    }

    @Test fun rejectsInvalidMotion() {
        for (bad in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { FlingTrajectory(bad) }
            assertFailsWith<IllegalArgumentException> { FlingTrajectory(500.0).distanceAt(bad) }
        }
    }
}
