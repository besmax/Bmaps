/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.graphics.MirVertexBuffer
import bes.max.bmaps.core.mapengine.render.withBackground
import androidx.compose.ui.graphics.Color
import bes.max.mir.graphics.GraphicsFrame
import bes.max.mir.graphics.QuadVertexBuffer
import bes.max.mir.graphics.TextureSlotCache
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MirSlotCacheTest {
    @Test
    fun backgroundSharesTheUploadBudgetWithTheTileAtlas() {
        val preview = MirPixels(1, 1, ByteArray(4))
        val atlas = MirPixels(2048, 1024, ByteArray(8 * 1024 * 1024), preview)
        val tile = MirGraphicsQuad(atlas, floatArrayOf(0f, 0f, 4f, 0f, 4f, 4f, 0f, 4f), 1f)
        val frame = MirGraphicsFrame(4, 4, listOf(tile), rasterEnd = 1).withBackground(Color.White)
        val cache = MirSlotCache()
        val staged = cache.stage(frame)
        assertSame(preview, staged.draws.last().image)
        assertTrue(cache.render(staged, { _, _ -> true }) { true })
        assertTrue(cache.canAdvance(frame, staged))
        assertSame(frame, cache.stage(frame))
        assertTrue(cache.render(frame, { _, image -> image === atlas }) { slots ->
            assertEquals(1L shl slots.last(), cache.atlasSlots)
            true
        })
    }

    @Test
    fun mapBackgroundAndTileSubmitThroughMirWithoutCopyingTheTile() {
        val image = MirPixels(1, 1, byteArrayOf(0, 0, 0, -1))
        val tile = MirGraphicsQuad(image, floatArrayOf(1f, 1f, 3f, 1f, 3f, 3f, 1f, 3f), 0.5f)
        val frame: GraphicsFrame = MirGraphicsFrame(4, 4, listOf(tile), rasterEnd = 1).withBackground(Color.White)
        val cache: TextureSlotCache = MirSlotCache()
        val vertices: QuadVertexBuffer = MirVertexBuffer()
        val staged = cache.stage(frame)
        assertSame(frame, staged)
        assertSame(tile, staged.draws.last())
        assertEquals(1, staged.rasterStart)
        assertEquals(2, staged.rasterEnd)

        val uploads = mutableMapOf<Int, MirPixels>()
        assertTrue(cache.render(staged, upload = { slot, pixels ->
            uploads[slot] = pixels
            true
        }, submit = { slots ->
            assertTrue(uploads.getValue(slots[0]).opaque)
            assertSame(image, uploads[slots[1]])
            val background = floatArrayOf(0f, 0f, 4f, 0f, 4f, 4f, 0f, 4f, 1f)
            assertContentEquals(background + tile.xy + tile.opacity, vertices.pack(staged))
            true
        }))
    }
}
