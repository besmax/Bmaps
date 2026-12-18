/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.math.*
import kotlin.test.*

class ProbeMotionTest {
    @Test fun physicalVelocitiesShareOneFrameClock() {
        val start = 1234567890000L
        fun frame(motion: Motion) = reference(motion, start, start + 100000000L, 800, 600)
        val pan = frame(Motion.Pan)
        assertEquals(start + 100000000L, pan.timestampNanos)
        assertEquals(500f, pan.x, .001f)
        assertEquals(300f, pan.y, .001f)
        val radius = 48 * 2.0.pow(.2)
        assertEquals(400 + radius, frame(Motion.Zoom).x.toDouble(), .001)
        val angle = PI / 20
        assertEquals(300 + 48 * sin(angle), frame(Motion.Rotation).y.toDouble(), .001)
        assertEquals(500 + radius * cos(angle), frame(Motion.Combined).x.toDouble(), .001)
        assertEquals(300 + radius * sin(angle), frame(Motion.Combined).y.toDouble(), .001)
    }

    @Test fun motionStaysVisibleAfterResize() {
        for (motion in Motion.entries) for (ms in 0..4000 step 5) {
            val point = reference(motion, 0, ms * 1000000L, 360, 240)
            assertTrue(point.x in 18f..342f && point.y in 18f..222f)
        }
    }
}
