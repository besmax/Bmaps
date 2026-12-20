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
import kotlin.test.assertTrue

class TileBackdropTest {
    private val cache = TextureSlotCache()

    private fun tile(side: Int = 1) = TexturedQuad(
        TextureImage(side, side, ByteArray(side * side * 4) { -1 }),
        floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f), 1f,
    )

    @Test fun residentTileSurvivesWhenOverviewExceedsUploadBudget() {
        val resident = tile()
        assertTrue(cache.render(GraphicsFrame(1, 1, listOf(resident)), { _, _ -> true }, { true }))
        val current = tile(1024)
        val overview = tile(1024)
        val frame = GraphicsFrame(1, 1, listOf(current), rasterEnd = 1,
            backdrop = listOf(overview, tile(), resident))
        assertEquals(frame.draws, cache.stage(frame).draws)
        val staged = cache.stageTiles(frame)
        assertEquals(listOf(overview, resident, current), staged.draws)
        assertEquals(2, staged.rasterStart)
        assertEquals(3, staged.rasterEnd)
        assertTrue(cache.render(staged, { _, _ -> true }, { true }))
    }

    @Test fun mandatoryDrawsKeepTheirSlotsWhenBackdropOverflows() {
        val background = tile()
        val raster = tile()
        val overlay = tile()
        val tiles = List(70) { tile() }
        val frame = GraphicsFrame(1, 1, listOf(background, raster, overlay), rasterStart = 1, rasterEnd = 2,
            backdrop = tiles)
        val staged = cache.stageTiles(frame)
        assertEquals(listOf(background) + tiles.take(61) + raster + overlay, staged.draws)
        assertTrue(cache.render(staged, { _, _ -> true }, { true }))
        assertTrue(!cache.canAdvance(frame, staged))
    }

    @Test fun translucentBackdropIsNeverPartiallyAdmitted() {
        val tiles = List(64) { tile() } + tile().copy(opacity = .5f)
        val frame = GraphicsFrame(1, 1, listOf(tile()), backdrop = tiles)
        assertEquals(frame.draws, cache.stageTiles(frame).draws)
    }
}
