/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TileStreamImageTest {
    @Test fun premultipliedBoxFilterKeepsThinLine() = runTest {
        val target = TileTarget(TileAddress(0,0,0), 3, 1, 1, 1, 0)
        val bytes = ByteArray(12)
        bytes[4] = -1
        bytes[7] = -1
        val painter = rgbaTilePainter()
        assertContentEquals(byteArrayOf(85,0,0,85), painter.paint(target, bytes).ok().rgba)
        assertIs<MirResult.Err>(painter.paint(target, ByteArray(4)))
    }

    @Test fun overviewFitsSurfaceAndStartsInCenter() {
        val level = TileLevel(13, 33L*512, 34L*512, 512, 512, 1.0/512, firstColumn = 4771, firstRow = 2366)
        val layer = drawing.copy(levels = listOf(level), coverage = listOf(SceneBounds(0.0,0.0,33.0,34.0)))
        val area = SceneViewport(Camera(16.5,17.0,32.0,0.0),1080,2376)
        val plan = admit(listOf(layer), listOf(TilePlacement(layer.id)), area, limits, emptyMap())
        assertFalse(plan.limited)
        assertEquals(1122, plan.cells.size)
        assertEquals(25, plan.pages.size)
        assertEquals(4595712L, plan.cells.sumOf { it.target.size })
        assertEquals(32, plan.cells.first().target.outputWidth)
        assertTrue(plan.cells.first().target.address.column in 4786L..4788L)
    }

    @Test fun failedAndMissingMembersRemainDistinct() = runTest {
        var fail = true
        val calls = mutableListOf<Long>()
        val layer = drawing.copy(reader = TileReader { address, _ ->
            calls += address.column
            when {
                address.column == 0L -> MirResult.Err(MirError.Missing)
                address.column == 1L && fail -> MirResult.Err(MirError.SourceFailure)
                else -> MirResult.Ok(byteArrayOf(1))
            }
        }, painter = solid)
        val stream = openTileStream(backgroundScope, limits.copy(maxImages = 1)) {}.ok()
        stream.replace(listOf(layer)).ok()
        stream.compose(listOf(TilePlacement(layer.id, forcedLevel = 9))).ok()
        stream.update(SceneViewport(Camera(500.0,64.0,1.0,0.0),1000,128),1).ok()
        val first = stream.settled()
        assertEquals(1, first.missing)
        assertEquals(1, first.failed)
        assertEquals(1, first.graphics.draws.size)
        stream.finish(first, TileSubmission.Submitted).ok()
        fail = false
        stream.retryFailed(layer.id).ok()
        val second = stream.settled()
        assertEquals(0, second.failed)
        assertEquals(listOf(0L,1L,1L,2L,3L), calls.sorted())
        stream.finish(second, TileSubmission.Submitted).ok()
        stream.close().ok()
    }
}
