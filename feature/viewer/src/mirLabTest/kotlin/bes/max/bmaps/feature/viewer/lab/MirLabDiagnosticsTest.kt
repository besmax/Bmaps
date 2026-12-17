/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MirLabDiagnosticsTest {
    @Test fun timingUsesIntervalsAndPublishesOnlyWhenTheWindowIsFull() {
        val sampler = MirLabFrameSampler(windowNanos = 64_000_000L)

        for (frame in 0..3) assertNull(sampler.recordFrame(frame * 16_000_000L))
        val timing = assertNotNull(sampler.recordFrame(64_000_000L))

        assertEquals(62.5, timing.framesPerSecond, .0001)
        assertEquals(16.0, timing.meanFrameMillis, .0001)
        assertEquals(16.0, timing.maxFrameMillis, .0001)
    }

    @Test fun irregularFramesKeepTheirWorstIntervalAndTheNextWindowStartsAtTheBoundary() {
        val sampler = MirLabFrameSampler(windowNanos = 100_000_000L)

        for (time in listOf(0L, 10L, 40L, 60L)) assertNull(sampler.recordFrame(time * 1_000_000L))
        val first = assertNotNull(sampler.recordFrame(100_000_000L))
        assertEquals(40.0, first.framesPerSecond, .0001)
        assertEquals(25.0, first.meanFrameMillis, .0001)
        assertEquals(40.0, first.maxFrameMillis, .0001)

        assertNull(sampler.recordFrame(150_000_000L))
        val second = assertNotNull(sampler.recordFrame(200_000_000L))
        assertEquals(20.0, second.framesPerSecond, .0001)
        assertEquals(50.0, second.meanFrameMillis, .0001)
        assertEquals(50.0, second.maxFrameMillis, .0001)
    }

    @Test fun duplicateTimestampsAreIgnoredAndAClockResetDiscardsThePartialWindow() {
        val sampler = MirLabFrameSampler(windowNanos = 40_000_000L)

        assertNull(sampler.recordFrame(-5_000_000L))
        assertNull(sampler.recordFrame(5_000_000L))
        assertNull(sampler.recordFrame(5_000_000L))
        assertNull(sampler.recordFrame(0))
        assertNull(sampler.recordFrame(20_000_000L))
        assertNull(sampler.recordFrame(20_000_000L))
        val timing = assertNotNull(sampler.recordFrame(40_000_000L))

        assertEquals(50.0, timing.framesPerSecond, .0001)
        assertEquals(20.0, timing.meanFrameMillis, .0001)
        assertEquals(20.0, timing.maxFrameMillis, .0001)
    }

    @Test fun aLongForegroundFrameStaysInTheTimingSample() {
        val sampler = MirLabFrameSampler(windowNanos = 100_000_000L)

        assertNull(sampler.recordFrame(0))
        assertNull(sampler.recordFrame(10_000_000L))
        val timing = assertNotNull(sampler.recordFrame(200_000_000L))

        assertEquals(10.0, timing.framesPerSecond, .0001)
        assertEquals(100.0, timing.meanFrameMillis, .0001)
        assertEquals(190.0, timing.maxFrameMillis, .0001)
    }
}
