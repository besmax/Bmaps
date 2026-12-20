/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import bes.max.mir.graphics.TextureImage
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TileStreamPresentationTest {
    @Test fun fadeReusesImageAndStopsAfterSubmission() = runTest {
        val wakes = mutableListOf<Long>()
        val stream = openTileStream(backgroundScope, limits) { wakes += it }.ok()
        val layer = drawing.copy(
            reader = TileReader { _, _ -> MirResult.Ok(byteArrayOf(1)) },
            painter = TilePainter { t, _ ->
                MirResult.Ok(TextureImage(t.outputWidth, t.outputHeight, ByteArray(t.size.toInt()) { -1 }))
            },
        )
        stream.replace(listOf(layer)).ok()
        stream.update(small, 1).ok()
        val first = stream.settled()
        assertTrue(first.animating)
        val quad = first.graphics.draws.single()
        assertEquals(.12f, quad.opacity)
        wakes.clear()
        stream.finish(first, TileSubmission.Submitted).ok()
        assertEquals(listOf(1L), wakes)
        val early = stream.acquire(30_000_000).ok()
        assertEquals(.2575f, early.graphics.draws.single().opacity, .0001f)
        stream.finish(early, TileSubmission.Submitted).ok()
        wakes.clear()
        val mid = stream.acquire(60000000).ok()
        assertSame(quad.image, mid.graphics.draws.single().image)
        assertTrue(mid.graphics.draws.single().opacity in .5f.. .65f)
        wakes.clear()
        stream.finish(mid, TileSubmission.Dropped).ok()
        assertTrue(wakes.isEmpty())
        val end = stream.acquire(120000000).ok()
        assertFalse(end.animating)
        assertEquals(1f, end.graphics.draws.single().opacity)
        stream.finish(end, TileSubmission.Submitted).ok()
        assertTrue(wakes.isEmpty())
        stream.compose(listOf(TilePlacement(layer.id, forcedLevel = 2))).ok()
        val waiting = stream.acquire(130000000).ok()
        assertSame(quad.image, waiting.graphics.draws.single().image)
        stream.finish(waiting, TileSubmission.ContextLost).ok()
        assertIs<MirResult.Err>(stream.acquire(130000000))
        stream.suspendSurface(1).ok()
        stream.update(small, 2).ok()
        assertIs<MirResult.Err>(stream.suspendSurface(1))
        stream.close().ok()
    }
}
