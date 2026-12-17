/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

class MirSlotCacheTest {
    private val cache = MirSlotCache()
    private val slots = arrayOfNulls<MirPixels>(64)
    private val uploads = mutableListOf<MirPixels>()

    private fun pixel() = MirPixels(1, 1, ByteArray(4))

    private fun quad(image: MirPixels) = MirGraphicsQuad(
        image, floatArrayOf(0f, 0f, 16f, 0f, 16f, 16f, 0f, 16f), 1f
    )

    private fun upload(index: Int, image: MirPixels): Boolean {
        slots[index] = image
        uploads.add(image)
        return true
    }

    private fun render(images: List<MirPixels>) {
        var submissions = 0
        val frame = MirGraphicsFrame(16, 16, images.map(::quad))
        assertTrue(cache.render(frame, ::upload) { indices ->
            submissions++
            assertEquals(images.size, indices.size)
            images.forEachIndexed { i, image -> assertSame(image, slots[indices[i]]) }
            true
        })
        assertEquals(1, submissions)
    }

    @Test
    fun cachesByImageInstanceAndPreservesDrawOrderAcrossReplacement() {
        val resident = List(64) { pixel() }
        render(resident + resident.first())
        assertEquals(64, uploads.size)
        uploads.clear()
        val replacement = pixel()
        render(listOf(replacement) + resident.dropLast(1).reversed() + replacement)
        assertEquals(listOf(replacement), uploads)
        uploads.clear()
        render(resident)
        assertEquals(listOf(resident.last()), uploads)
    }

    @Test
    fun repeatedLargeTileReplacementStaysBelowNativeResidencyLimit() {
        val rgba = ByteArray(1024 * 1024 * 4)
        repeat(40) {
            render(listOf(MirPixels(1024, 1024, rgba)))
            assertTrue(slots.sumOf { it?.rgba?.size ?: 0 } + rgba.size <= 128 * 1024 * 1024)
        }
    }

    @Test
    fun rejectsMoreThan64DistinctImagesInAFrame() {
        val frame = MirGraphicsFrame(16, 16, List(65) { quad(pixel()) })
        assertFalse(cache.render(frame, ::upload) { fail("Submitted more images than slots") })
    }

    @Test
    fun uploadBudgetCountsOnlyNewImagesAndIncludesExactlyEightMiB() {
        val halfBudget = 4 * 1024 * 1024
        val first = MirPixels(1024, 1024, ByteArray(halfBudget))
        val second = MirPixels(1024, 1024, ByteArray(halfBudget))
        val extra = pixel()
        render(listOf(first, second, first))
        assertEquals(2, uploads.size)
        render(listOf(first, extra, second))
        assertEquals(3, uploads.size)

        cache.reset()
        uploads.clear()
        val overBudget = MirGraphicsFrame(16, 16, listOf(first, second, extra).map(::quad))
        assertFalse(cache.render(overBudget, ::upload) { fail("Submitted an over-budget frame") })
        assertTrue(uploads.sumOf { it.rgba.size } <= 2 * halfBudget)
    }

    @Test
    fun rejectsInvalidFrameGeometryOpacityAndPixelStorage() {
        val draw = quad(pixel())
        val frame = MirGraphicsFrame(16, 16, listOf(draw))
        val invalidDraws = listOf(
            draw.copy(xy = FloatArray(7)),
            draw.copy(xy = FloatArray(9)),
            draw.copy(xy = draw.xy.copyOf().apply { this[6] = Float.NaN }),
            draw.copy(xy = draw.xy.copyOf().apply { this[7] = Float.MAX_VALUE }),
            draw.copy(opacity = -0.01f),
            draw.copy(opacity = 1.01f),
            draw.copy(opacity = Float.NaN),
            draw.copy(image = MirPixels(0, 1, ByteArray(0))),
            draw.copy(image = MirPixels(1, -1, ByteArray(0))),
            draw.copy(image = MirPixels(1, 1, ByteArray(3))),
            draw.copy(image = MirPixels(1, 1, ByteArray(5))),
            draw.copy(image = MirPixels(1 shl 30, 1 shl 30, ByteArray(0))),
        )
        val invalidFrames = invalidDraws.map { frame.copy(draws = listOf(it)) } +
            listOf(frame.copy(width = 0), frame.copy(height = -1))
        for (invalid in invalidFrames) {
            assertFalse(cache.render(invalid, ::upload) { fail("Submitted an invalid frame") })
            cache.reset()
        }
    }

    @Test
    fun propagatesUploadAndSubmitFailuresAndReuploadsAfterReset() {
        val images = listOf(pixel(), pixel())
        val frame = MirGraphicsFrame(16, 16, images.map(::quad))
        assertFalse(cache.render(frame, { index, image ->
            image !== images.last() && upload(index, image)
        }) { fail("Submitted after a failed upload") })
        cache.reset()
        assertFalse(cache.render(frame, ::upload) { false })
        cache.reset()
        slots.fill(null)
        uploads.clear()
        render(images)
        assertEquals(2, uploads.size)
    }

    @Test
    fun submitsAnEmptyFrameWithoutUploading() {
        render(emptyList())
        assertTrue(uploads.isEmpty())
    }
}
