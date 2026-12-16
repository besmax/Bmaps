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
import kotlin.test.assertTrue

class ProbeProducerTest {
    private val first = ProbeFrame(9_000_000_001L, 21.75f, 35.5f)
    private val second = ProbeFrame(9_016_666_667L, -2.25f, 197.75f)
    private val posted = mutableListOf<Mark>()
    private var writable = true
    private val producer = ProbeProducer { frame, background, fill, radius ->
        posted += Mark(frame.timestampNanos, frame.x, frame.y, background, fill, radius)
        writable
    }

    @Test
    fun drawsLatestReferenceInPhysicalPixelsWithoutClampingToBounds() {
        producer.submit(first)
        producer.submit(second)
        producer.setVisible(true)
        assertTrue(posted.isEmpty())

        producer.surfaceAvailable(100, 150)
        assertEquals(
            listOf(Mark(9_016_666_667L, -2.25f, 197.75f, 0xFF112233.toInt(), 0xFF00FFFF.toInt(), 10f)),
            posted,
        )
    }

    @Test
    fun waitsForAFrameAndPostsOncePerDistinctSampleEvenAtRest() {
        showSurface()
        assertTrue(posted.isEmpty())
        producer.submit(first)
        producer.submit(first)
        producer.setVisible(true)
        producer.surfaceChanged(320, 240)
        producer.submit(ProbeFrame(second.timestampNanos, first.x, first.y))
        assertEquals(listOf(first.timestampNanos, second.timestampNanos), timestamps())
    }

    @Test
    fun redrawsAfterResizeAndDefersWhileEitherDimensionIsEmpty() {
        showSurface()
        producer.submit(first)
        producer.surfaceChanged(240, 320)
        assertEquals(listOf(first.timestampNanos, first.timestampNanos), timestamps())
        producer.surfaceChanged(0, 320)
        producer.submit(second)
        producer.surfaceChanged(240, 0)
        assertEquals(2, posted.size)
        producer.surfaceChanged(240, 320)
        assertEquals(listOf(first.timestampNanos, first.timestampNanos, second.timestampNanos), timestamps())
    }

    @Test
    fun hiddenViewRetainsOnlyTheNewestFrameAndRepaintsOnReturn() {
        producer.surfaceAvailable(320, 240)
        producer.submit(first)
        producer.submit(second)
        assertTrue(posted.isEmpty())
        producer.setVisible(true)
        producer.setVisible(false)
        producer.surfaceChanged(640, 480)
        assertEquals(listOf(second.timestampNanos), timestamps())
        producer.setVisible(true)
        assertEquals(listOf(second.timestampNanos, second.timestampNanos), timestamps())
    }

    @Test
    fun destroyedSurfaceIgnoresResizeUntilReplacementArrives() {
        showSurface()
        producer.submit(first)
        producer.surfaceDestroyed()
        producer.surfaceChanged(320, 240)
        producer.submit(second)
        assertEquals(listOf(first.timestampNanos), timestamps())
        producer.surfaceAvailable(320, 240)
        assertEquals(listOf(first.timestampNanos, second.timestampNanos), timestamps())
    }

    @Test
    fun failedLockDoesNotConsumeTheSampleOrSpin() {
        showSurface()
        writable = false
        producer.submit(first)
        assertEquals(1, posted.size)
        writable = true
        producer.submit(first)
        producer.submit(first)
        assertEquals(2, posted.size)
    }

    @Test
    fun releasedViewCannotResumeDrawingAfterCandidateSwitch() {
        showSurface()
        producer.submit(first)
        producer.dispose()
        producer.dispose()
        producer.submit(second)
        producer.surfaceDestroyed()
        producer.setVisible(false)
        producer.surfaceAvailable(320, 240)
        producer.setVisible(true)
        producer.surfaceChanged(640, 480)
        assertEquals(listOf(first.timestampNanos), timestamps())
    }

    private fun showSurface() {
        producer.setVisible(true)
        producer.surfaceAvailable(320, 240)
    }

    private fun timestamps() = posted.map { it.timestamp }

    private data class Mark(
        val timestamp: Long,
        val x: Float,
        val y: Float,
        val background: Int,
        val fill: Int,
        val radius: Float,
    )
}
