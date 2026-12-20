/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

class TextureSlotCacheTest {
    @Test fun clippedContinuousPreviewDoesNotEnableQuadrantSampling() {
        val tile = TextureImage(2, 2, ByteArray(16), pixel(), quadrantAtlas = false)
        val crop = quad(tile).copy(uv = floatArrayOf(0f,0f,.5f,0f,.5f,.5f,0f,.5f))
        val frame = GraphicsFrame(16, 16, listOf(crop))
        assertTrue(cache.render(cache.stage(frame), ::upload) {
            assertEquals(0L, cache.atlasSlots)
            true
        })
    }

    @Test fun labelPageUsesSharedSlotAndPreservesLegacyPacking() {
        val page = TextureImage(8, 8, ByteArray(256))
        val uv = floatArrayOf(.25f,.25f,.5f,.25f,.5f,.5f,.25f,.5f)
        val frame = GraphicsFrame(16, 16, listOf(quad(page).copy(uv = uv), quad(page)))
        val buffer = QuadVertexBuffer()
        assertTrue(cache.render(frame, ::upload) { slots ->
            assertEquals(slots[0], slots[1])
            val packed = buffer.pack(frame)
            assertEquals(34, packed.size)
            assertTrue(uv.contentEquals(packed.copyOfRange(9,17)))
            assertEquals(1f, packed.last())
            true
        })
        assertEquals(1, uploads.size)
        assertFalse(cache.render(frame.copy(draws = listOf(quad(page).copy(uv = uv.copyOf().apply { this[0] = Float.NaN }))), ::upload) { true })
        assertEquals(9, buffer.pack(GraphicsFrame(16, 16, listOf(quad(page)))).size)
    }

    private val cache = TextureSlotCache()
    private val slots = arrayOfNulls<TextureImage>(64)
    private val uploads = mutableListOf<TextureImage>()

    private fun pixel() = TextureImage(1, 1, ByteArray(4))

    private fun quad(image: TextureImage) = TexturedQuad(
        image, floatArrayOf(0f, 0f, 16f, 0f, 16f, 16f, 0f, 16f), 1f
    )

    private fun upload(index: Int, image: TextureImage): Boolean {
        slots[index] = image
        uploads.add(image)
        return true
    }

    private fun render(images: List<TextureImage>) {
        var submissions = 0
        val frame = GraphicsFrame(16, 16, images.map(::quad))
        assertTrue(cache.render(frame, ::upload) { indices ->
            submissions++
            assertEquals(images.size, indices.size)
            images.forEachIndexed { i, image -> assertSame(image, slots[indices[i]]) }
            true
        })
        assertEquals(1, submissions)
    }

    @Test
    fun denseTransfersReuseStorageAndPreserveEverySlotCoordinateAndOpacityBit() {
        val images = List(63) { pixel() } + TextureImage(2, 2, ByteArray(16), pixel())
        val vertices = QuadVertexBuffer()
        val frame = GraphicsFrame(1920, 1080, List(10_000) { i ->
            TexturedQuad(images[i % 64], floatArrayOf(-0f, i.toFloat(), -3.25f, 4f, i + 0.125f, -6f, 7f, 8f),
                (i % 256) / 255f)
        })
        var previousSlots: IntArray? = null
        var previousVertices: FloatArray? = null
        for (next in listOf(frame, frame.copy(draws = frame.draws.reversed()), frame)) {
            assertTrue(cache.render(next, ::upload) { indices ->
                val data = vertices.pack(next)
                if (previousSlots != null) {
                    assertSame(previousSlots, indices)
                    assertSame(previousVertices, data)
                }
                previousSlots = indices
                previousVertices = data
                assertEquals(400_000, indices.size * Int.SIZE_BYTES + data.size * Float.SIZE_BYTES)
                assertEquals(Long.MIN_VALUE, cache.atlasSlots)
                next.draws.forEachIndexed { index, draw ->
                    assertSame(draw.image, slots[indices[index]])
                    for (axis in 0..7) assertEquals(draw.xy[axis].toRawBits(), data[index * 9 + axis].toRawBits())
                    assertEquals(draw.opacity.toRawBits(), data[index * 9 + 8].toRawBits())
                }
                true
            })
        }
        assertEquals(64, uploads.size)
    }

    @Test
    fun shrinkingAndClearingNeverSubmitStaleVerticesOrAtlasBits() {
        val tile = pixel()
        val page = TextureImage(2, 2, ByteArray(16), tile)
        val buffer = QuadVertexBuffer()
        for (images in listOf(listOf(page, tile), listOf(tile), emptyList(), listOf(tile, page))) {
            val frame = GraphicsFrame(32, 32, images.map(::quad))
            assertTrue(cache.render(frame, ::upload) { indices ->
                assertEquals(images.size, indices.size)
                assertEquals(images.size * 9, buffer.pack(frame).size)
                assertEquals(if (page in images) 1L else 0L, cache.atlasSlots)
                true
            })
        }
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
    fun refinedFramesKeepAllParentsVisibleWithinTheUploadLimitEvenAfterLoss() {
        val pages = List(16) {
            TextureImage(512, 512, ByteArray(512 * 512 * 4), preview = TextureImage(256, 256, ByteArray(256 * 256 * 4)))
        }
        val overlay = TextureImage(1024, 512, ByteArray(2 * 1024 * 1024))
        val frame = GraphicsFrame(1920, 3000, (pages + overlay).map(::quad))
        repeat(2) {
            cache.reset()
            slots.fill(null)
            var submitted = 0
            var refined = 0
            do {
                uploads.clear()
                val staged = cache.stage(frame)
                assertTrue(cache.render(staged, ::upload) { indices ->
                    assertEquals(17, indices.size)
                    assertSame(overlay, slots[indices.last()])
                    for ((i, page) in pages.withIndex()) {
                        val image = slots[indices[i]]
                        assertTrue(image === page || image === page.preview)
                    }
                    val progress = pages.indices.count { slots[indices[it]] === pages[it] }
                    if (submitted > 0) assertTrue(progress > refined)
                    refined = progress
                    true
                })
                assertTrue(uploads.sumOf { it.rgba.size } <= 8 * 1024 * 1024)
                assertTrue(++submitted <= 4)
                assertEquals(refined < 16, cache.canAdvance(frame, staged))
            } while (staged !== frame)
            assertEquals(16, refined)
        }
    }

    @Test
    fun onlyRefinedSlotsAreMarkedForIndependentQuadrantSampling() {
        val tile = pixel()
        val atlas = TextureImage(2, 2, ByteArray(16), tile)
        val frame = GraphicsFrame(16, 16, listOf(quad(tile), quad(atlas), quad(atlas), quad(pixel())))
        assertTrue(cache.render(frame, ::upload) { indices ->
            assertEquals(indices[1], indices[2])
            assertEquals(1L shl indices[1], cache.atlasSlots)
            true
        })
    }

    @Test
    fun pageThatCannotFitOneUploadKeepsItsPreviewWithoutRescheduling() {
        val preview = TextureImage(1024, 1024, ByteArray(4 * 1024 * 1024))
        val page = TextureImage(2048, 2048, ByteArray(16 * 1024 * 1024), preview)
        val frame = GraphicsFrame(1920, 3000, listOf(quad(page)))
        val staged = cache.stage(frame)
        assertSame(preview, staged.draws.single().image)
        assertTrue(cache.render(staged, ::upload) { true })
        assertFalse(cache.canAdvance(frame, staged))
    }

    @Test
    fun alternatingViewportsAndHealthyResizeKeepResidentImagesUntilResourceLoss() {
        val rgba = ByteArray(256 * 256 * 4)
        val tiles = List(12) { TextureImage(256, 256, rgba) }
        val pin = pixel()
        repeat(100) {
            val start = it % 2
            render(tiles.subList(start, start + 11) + pin)
        }
        assertEquals(13, uploads.size)
        val resized = GraphicsFrame(640, 480, listOf(quad(pin), quad(tiles.first())))
        assertTrue(cache.render(resized, ::upload) { true })
        assertEquals(13, uploads.size)

        cache.reset()
        slots.fill(null)
        assertTrue(cache.render(resized, ::upload) { indices ->
            assertSame(pin, slots[indices[0]])
            assertSame(tiles.first(), slots[indices[1]])
            true
        })
        assertEquals(15, uploads.size)
    }

    @Test
    fun mixedSizesLeaveSpaceForDeferredTextureDestruction() {
        val sizes = listOf(256, 512, 1024)
        val buffers = sizes.associateWith { ByteArray(it * it * 4) }
        repeat(100) { cycle ->
            val size = sizes[cycle % sizes.size]
            val previous = slots.sumOf { it?.rgba?.size ?: 0 }
            uploads.clear()
            render(List(minOf(64, 8 * 1024 * 1024 / buffers.getValue(size).size)) {
                TextureImage(size, size, buffers.getValue(size))
            })
            assertTrue(previous + uploads.sumOf { it.rgba.size } <= 128 * 1024 * 1024)
        }
    }

    @Test
    fun repeatedLargeTileReplacementStaysBelowNativeResidencyLimit() {
        val rgba = ByteArray(1024 * 1024 * 4)
        repeat(40) {
            render(listOf(TextureImage(1024, 1024, rgba)))
            assertTrue(slots.sumOf { it?.rgba?.size ?: 0 } + rgba.size <= 128 * 1024 * 1024)
        }
    }

    @Test
    fun rejectsMoreThan64DistinctImagesInAFrame() {
        val frame = GraphicsFrame(16, 16, List(65) { quad(pixel()) })
        assertFalse(cache.render(frame, ::upload) { fail("Submitted more images than slots") })
    }

    @Test
    fun uploadBudgetCountsOnlyNewImagesAndIncludesExactlyEightMiB() {
        val halfBudget = 4 * 1024 * 1024
        val first = TextureImage(1024, 1024, ByteArray(halfBudget))
        val second = TextureImage(1024, 1024, ByteArray(halfBudget))
        val extra = pixel()
        render(listOf(first, second, first))
        assertEquals(2, uploads.size)
        render(listOf(first, extra, second))
        assertEquals(3, uploads.size)

        cache.reset()
        uploads.clear()
        val overBudget = GraphicsFrame(16, 16, listOf(first, second, extra).map(::quad))
        assertFalse(cache.render(overBudget, ::upload) { fail("Submitted an over-budget frame") })
        assertTrue(uploads.sumOf { it.rgba.size } <= 2 * halfBudget)
    }

    @Test
    fun rejectsUnevenAtlasQuadrantsBeforeUploading() {
        val preview = pixel()
        val images = listOf(
            TextureImage(3, 2, ByteArray(24), preview),
            TextureImage(2, 3, ByteArray(24), preview),
        )
        for (image in images) {
            val frame = GraphicsFrame(16, 16, listOf(quad(image)))
            assertFalse(cache.render(frame, ::upload) { fail("Submitted an invalid atlas") })
        }
        assertTrue(uploads.isEmpty())
    }

    @Test
    fun rejectsInvalidFrameGeometryOpacityAndPixelStorage() {
        val draw = quad(pixel())
        val frame = GraphicsFrame(16, 16, listOf(draw))
        val invalidDraws = listOf(
            draw.copy(xy = FloatArray(7)),
            draw.copy(xy = FloatArray(9)),
            draw.copy(xy = draw.xy.copyOf().apply { this[6] = Float.NaN }),
            draw.copy(xy = draw.xy.copyOf().apply { this[7] = Float.MAX_VALUE }),
            draw.copy(opacity = -0.01f),
            draw.copy(opacity = 1.01f),
            draw.copy(opacity = Float.NaN),
            draw.copy(image = TextureImage(0, 1, ByteArray(0))),
            draw.copy(image = TextureImage(1, -1, ByteArray(0))),
            draw.copy(image = TextureImage(1, 1, ByteArray(3))),
            draw.copy(image = TextureImage(1, 1, ByteArray(5))),
            draw.copy(image = TextureImage(1 shl 30, 1 shl 30, ByteArray(0))),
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
        val frame = GraphicsFrame(16, 16, images.map(::quad))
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
    fun keepsRasterTransitionsBetweenBackgroundAndOverlayDuringRefinement() {
        val background = pixel()
        val backdrop = pixel()
        val preview = pixel()
        val page = TextureImage(2048, 1024, ByteArray(8 * 1024 * 1024), preview)
        val oldPreview = pixel()
        val old = TextureImage(2, 2, ByteArray(16), oldPreview)
        val overlay = pixel()
        render(listOf(oldPreview))
        val frame = GraphicsFrame(
            16, 16, listOf(background, page, overlay).map(::quad),
            outgoing = listOf(quad(old), quad(pixel())),
            backdrop = listOf(quad(backdrop)),
            rasterStart = 1, rasterEnd = 2,
        )
        val staged = cache.stage(frame)
        assertEquals(listOf(preview), staged.draws.subList(staged.rasterStart, staged.rasterEnd).map { it.image })
        assertEquals(listOf(background, backdrop, preview, oldPreview, overlay), staged.draws.map { it.image })
        assertTrue(cache.render(staged, ::upload) { true })
        assertTrue(cache.canAdvance(frame, staged))

        val refined = cache.stage(frame)
        assertEquals(listOf(background, backdrop, page, oldPreview, overlay), refined.draws.map { it.image })
        assertTrue(cache.render(refined, ::upload) { true })
        assertFalse(cache.canAdvance(frame, refined))
        cache.reset()
        assertEquals(listOf(background, backdrop, preview, overlay), cache.stage(frame).draws.map { it.image })
    }

    @Test
    fun rejectsMoreDrawsThanTheNativeBufferCanHoldBeforeUploading() {
        val draw = quad(pixel())
        val frame = GraphicsFrame(16, 16, List(10_001) { draw })
        assertFalse(cache.render(frame, ::upload) { fail("Submitted too many draws") })
        assertTrue(uploads.isEmpty())
    }

    @Test
    fun submitsAnEmptyFrameWithoutUploading() {
        render(emptyList())
        assertTrue(uploads.isEmpty())
    }
}
