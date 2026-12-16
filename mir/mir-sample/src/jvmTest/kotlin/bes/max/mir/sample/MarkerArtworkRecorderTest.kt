/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class MarkerArtworkRecorderTest {
    private val key = MarkerArtworkKey(id = 14, revision = 0, width = 2, height = 2)

    @Test
    fun uploadsTopDownPremultipliedRgbaAndProtectsCachedBytes() {
        val uploads = mutableListOf<MarkerArtworkPixels>()
        val recorder = MarkerArtworkRecorder(byteBudget = 16) { uploads += it }
        val pixels = assertNotNull(recorder.record(key) { buffer ->
            intArrayOf(0xff123456.toInt(), 0x80ff8101.toInt(), 0x00ffffff, 0x4000ff80).copyInto(buffer)
        })

        assertSame(pixels, uploads.single())
        assertEquals(key, pixels.key)
        val expected = byteArrayOf(18, 52, 86, -1, -128, 65, 1, -128, 0, 0, 0, 0, 0, 64, 32, 64)
        val copy = pixels.copyRgba()
        assertContentEquals(expected, copy)
        copy.fill(0)
        assertContentEquals(expected, pixels.copyRgba())
    }

    @Test
    fun sharesOneRecordingAcrossMovingInstancesAndChangesOnlyWithArtwork() {
        val uploads = mutableListOf<MarkerArtworkKey>()
        val recorder = MarkerArtworkRecorder(byteBudget = 128) { uploads += it.key }
        var drawings = 0
        val initial = MarkerPose(1f, 2f, .25f, .1f, -45f)
        val motion = MarkerMotion(initial)
        motion.retarget(MarkerPose(20f, 50f, 2f, 1f, 90f), 0, 120)
        val first = assertNotNull(recorder.record(key) { drawings++ })
        for (frame in 1L..120L) {
            val pose = motion.pose(frame)
            assertSame(first, recorder.record(key.copy()) {
                drawings++
                error("Unexpected recording at $pose")
            })
        }
        assertEquals(1, drawings)
        assertEquals(listOf(key), uploads)

        val changes = listOf(key.copy(revision = 1), key.copy(width = 3), key.copy(height = 3), key.copy(id = 15))
        for (change in changes) {
            val pixels = assertNotNull(recorder.record(change) { it.fill(-1) })
            assertEquals(change.width * change.height * 4, pixels.copyRgba().size)
            assertSame(pixels, recorder.record(change) { error("Repeated recording") })
        }
        assertEquals(listOf(key) + changes, uploads)
    }

    @Test
    fun evictsLeastRecentlyUsedPixelsUnderBothLimits() {
        val uploads = mutableListOf<Long>()
        val recorder = MarkerArtworkRecorder(byteBudget = 32, maxEntries = 2) { uploads += it.key.id }
        fun render(id: Long, width: Int = 1) =
            assertNotNull(recorder.record(key.copy(id = id, width = width)) { it.fill(-1) })

        val one = render(1)
        render(2)
        assertSame(one, render(1))
        render(3)
        assertSame(one, render(1))
        render(2)
        assertEquals(listOf(1L, 2L, 3L, 2L), uploads)

        render(4, width = 4)
        assertEquals(32L, recorder.bytes)
        render(1)
        render(2)
        assertEquals(16L, recorder.bytes)
        assertEquals(listOf(1L, 2L, 3L, 2L, 4L, 1L, 2L), uploads)
    }

    @Test
    fun rejectsInvalidOrOversizedRequestsBeforeDrawingWithoutEvicting() {
        assertFailsWith<IllegalArgumentException> { key.copy(width = 0) }
        assertFailsWith<IllegalArgumentException> { key.copy(height = -1) }
        val recorder = MarkerArtworkRecorder(byteBudget = 16) {}
        val first = assertNotNull(recorder.record(key) {})
        assertNull(recorder.record(key.copy(width = 3)) { error("Over budget") })
        val huge = key.copy(width = Int.MAX_VALUE, height = Int.MAX_VALUE)
        assertNull(recorder.record(huge) { error("Overflow") })
        assertSame(first, recorder.record(key) { error("Evicted") })
        assertEquals(16L, recorder.bytes)
    }

    @Test
    fun failuresLeaveNoFalseHitOrChargeAndCanBeRetried() {
        var attempts = 0
        val recorder = MarkerArtworkRecorder(byteBudget = 16) {
            if (++attempts == 1) error("Upload failed")
        }
        assertFailsWith<IllegalStateException> { recorder.record(key) { error("Read failed") } }
        assertFailsWith<IllegalStateException> { recorder.record(key) {} }
        assertEquals(0L, recorder.bytes)
        assertNotNull(recorder.record(key) {})
        assertEquals(2, attempts)
        assertEquals(16L, recorder.bytes)
    }
}
