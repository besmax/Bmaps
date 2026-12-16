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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetalProbeTest {
    private val marker = ProbeFrame(8_123_456_789L, 36.25f, 27.75f)
    private val draws = mutableListOf<MetalFrame>()
    private val probe = MetalProbe { draws.add(it) }

    @Test
    fun scalesBoundsOnlyAndRedrawsOncePerChange() {
        probe.update(false, marker)
        probe.layout(0.0, 40.0, 3.0, active = true)
        probe.layout(30.0, 40.0, 3.0, active = false)
        assertTrue(draws.isEmpty())

        probe.layout(30.0, 40.0, 3.0, active = true)
        probe.update(false, marker)
        probe.layout(30.0, 40.0, 3.0, active = true)
        val first = draws.single()
        assertEquals(90, first.width)
        assertEquals(120, first.height)
        assertEquals(marker, first.marker)
        assertTrue(first.presentsWithTransaction)

        probe.layout(55.25, 30.0, 2.0, active = true)
        assertEquals(2, draws.size)
        assertEquals(111, draws.last().width)
        assertEquals(60, draws.last().height)
        probe.update(true, marker)
        assertEquals(3, draws.size)
        assertFalse(draws.last().presentsWithTransaction)
    }

    @Test
    fun resumesWithLatestMarkerAndNeverSubmitsAfterRelease() {
        probe.layout(80.0, 60.0, 2.0, active = true)
        assertTrue(draws.isEmpty())
        probe.update(true, marker)
        probe.layout(80.0, 60.0, 2.0, active = false)
        probe.update(false, ProbeFrame(9L, 1f, 2f))
        val next = ProbeFrame(10L, 3f, 4f)
        probe.update(true, next)
        assertEquals(1, draws.size)
        probe.layout(80.0, 60.0, 2.0, active = true)
        probe.layout(0.0, 0.0, 2.0, active = true)
        probe.layout(80.0, 60.0, 2.0, active = true)
        probe.dispose()
        probe.dispose()
        probe.update(false, marker)
        probe.layout(40.0, 50.0, 3.0, active = true)
        assertEquals(listOf(marker, next, next), draws.map { it.marker })
    }

    @Test
    fun failedDrawableAcquisitionDoesNotConsumeTheFrame() {
        var attempts = 0
        val surface = MetalProbe { ++attempts > 1 }
        surface.layout(100.0, 100.0, 1.0, active = true)
        repeat(3) { surface.update(false, marker) }
        assertEquals(2, attempts)
    }

    @Test
    fun fillsTenPixelDiskAtFractionalTopLeftCoordinatesAndClipsToDrawable() {
        probe.layout(80.0, 60.0, 2.0, active = true)
        for (center in listOf(marker, ProbeFrame(2L, -2f, 1f), ProbeFrame(3L, 159.5f, 118.5f))) {
            probe.update(false, center)
            val frame = draws.last()
            val patch = requireNotNull(frame.patch())
            assertEquals(0xFF112233u.toInt(), frame.background)
            assertTrue(patch.left >= 0 && patch.top >= 0)
            assertTrue(patch.left + patch.width <= 160 && patch.top + patch.height <= 120)
            assertTrue(patch.width <= 21 && patch.height <= 21)
            for (y in 0 until 120) for (x in 0 until 160) {
                val dx = x + 0.5 - center.x
                val dy = y + 0.5 - center.y
                val expected = if (dx * dx + dy * dy <= 100) 0xFF00FFFFu else 0xFF112233u
                val column = x - patch.left
                val row = y - patch.top
                val actual = if (column in 0 until patch.width && row in 0 until patch.height) {
                    patch.pixels[row * patch.stride + column]
                } else frame.background
                assertEquals(expected.toInt(), actual)
            }
        }
        probe.update(false, ProbeFrame(4L, 180f, 30f))
        assertNull(draws.last().patch())
    }

    @Test
    fun lateDrawableCallbackKeepsSubmittedCandidateAndMarkerAndRejectsMissingTimes() {
        probe.layout(80.0, 60.0, 2.0, active = true)
        probe.update(false, marker)
        probe.update(true, ProbeFrame(12L, 5f, 6f))
        probe.dispose()
        val primary = draws.first()
        val alternate = draws.last()
        val log = requireNotNull(primary.presentationLog(9.125))
        assertTrue("presentsWithTransaction=true" in log)
        assertTrue("timestampNanos=8123456789" in log)
        assertTrue("x=36.25 y=27.75" in log)
        assertTrue("presentedTimeNanos=9125000000" in log)
        val other = requireNotNull(alternate.presentationLog(10.25))
        assertTrue("presentsWithTransaction=false" in other)
        assertTrue("timestampNanos=12 " in other)
        assertTrue("x=5.0 y=6.0" in other)
        assertTrue("presentedTimeNanos=10250000000" in other)
        for (time in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(primary.presentationLog(time))
        }
    }
}
