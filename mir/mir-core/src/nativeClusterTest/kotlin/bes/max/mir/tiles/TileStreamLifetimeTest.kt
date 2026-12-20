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

internal fun <T> MirResult<T>.ok() = assertIs<MirResult.Ok<T>>(this).value
internal val small = SceneViewport(Camera(50.0, 50.0, 1.0, 0.0), 24, 24)
internal val solid = TilePainter { target, _ ->
    MirResult.Ok(TextureImage(target.outputWidth, target.outputHeight, ByteArray(target.outputWidth * target.outputHeight * 4)))
}

internal suspend fun TileStream.settled(): TileFrame {
    repeat(5000) {
        val frame = acquire(0).ok()
        if (!frame.pending) return frame
        finish(frame, TileSubmission.Submitted).ok()
        delay(1)
    }
    error("Unsettled stream")
}

class TileStreamLifetimeTest {
    @Test fun streamSharesReadAndPaintAdmissionWithOtherClients() = runTest {
        val budget = TileWorkBudget(1, 1)
        val other = budget.client()
        val blockRead = CompletableDeferred<Unit>()
        val blockPaint = CompletableDeferred<Unit>()
        val read = CompletableDeferred<Unit>()
        val painted = CompletableDeferred<Unit>()
        val source = drawing.copy(
            reader = TileReader { _, _ -> read.complete(Unit); MirResult.Ok(byteArrayOf(1)) },
            painter = TilePainter { target, bytes -> painted.complete(Unit); solid.paint(target, bytes) },
        )
        val stream = openTileStream(backgroundScope, limits, budget) {}.ok()
        val first = launch(start = CoroutineStart.UNDISPATCHED) { other.read { blockRead.await() } }
        val second = launch(start = CoroutineStart.UNDISPATCHED) { other.prepare { blockPaint.await() } }
        try {
            stream.replace(listOf(source)).ok()
            stream.update(small, 1).ok()
            testScheduler.runCurrent()
            assertFalse(read.isCompleted)
            blockRead.complete(Unit)
            read.await()
            testScheduler.runCurrent()
            assertFalse(painted.isCompleted)
            blockPaint.complete(Unit)
            val frame = stream.settled()
            assertTrue(painted.isCompleted)
            stream.finish(frame, TileSubmission.Submitted).ok()
        } finally {
            first.cancelAndJoin()
            second.cancelAndJoin()
            stream.close().ok()
        }
    }

    @Test fun replaceDrainsAndDoesNotReviveRetiredReader() = runTest {
        val started = CompletableDeferred<Unit>()
        var retired = false
        val old = drawing.copy(reader = TileReader { _, _ ->
            started.complete(Unit)
            try { awaitCancellation() } finally { withContext(NonCancellable) { delay(10); retired = true } }
        })
        val stream = openTileStream(backgroundScope, limits) {}.ok()
        stream.replace(listOf(old)).ok()
        stream.update(small, 1).ok()
        started.await()
        val bad = old.copy(reader = TileReader { _, _ -> error("offline") })
        stream.replace(listOf(bad)).ok()
        assertTrue(retired)
        val frame = stream.settled()
        assertEquals(1, frame.failed)
        assertEquals(MirResult.Err(MirError.Busy), stream.close())
        stream.finish(frame, TileSubmission.Dropped).ok()
        stream.replace(listOf(old)).ok()
        stream.suspendSurface(1).ok()
        assertIs<MirResult.Err>(stream.update(small, 1))
        stream.update(small, 2).ok()
        stream.close().ok()
        stream.close().ok()
    }

    @Test fun paletteKeepsBytesAndBudgetRefusesOversizeReads() = runTest {
        var reads = 0
        val source = drawing.copy(reader = TileReader { _, _ -> reads++; MirResult.Ok(byteArrayOf(1)) }, painter = solid)
        val stream = openTileStream(backgroundScope, limits) {}.ok()
        stream.update(small, 1).ok()
        for (revision in 1L..2L) {
            stream.replace(listOf(source.copy(paintRevision = revision))).ok()
            val frame = stream.settled()
            assertEquals(1, frame.graphics.draws.size)
            stream.finish(frame, TileSubmission.Submitted).ok()
        }
        stream.replace(listOf(source.copy(sourceRevision = 2, cost = TileCost(Long.MAX_VALUE, 0, 0)))).ok()
        assertTrue(stream.acquire(0).ok().also { stream.finish(it, TileSubmission.Dropped) }.limited)
        assertEquals(1, reads)
        stream.close().ok()
    }
}
