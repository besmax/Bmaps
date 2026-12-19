/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TileStreamReviewTest {
    @Test fun packedOddEdgeAndPanKeepTexelBoundaryAndImage() = runTest {
        val layer = drawing.copy(
            levels = listOf(TileLevel(9,999,128,256,128,1.0)),
            reader = TileReader { _, _ -> MirResult.Ok(byteArrayOf(1)) },
            painter = solid,
        )
        val stream = openTileStream(backgroundScope, limits.copy(maxImages = 1)) {}.ok()
        stream.replace(listOf(layer)).ok()
        val pose = SceneViewport(Camera(500.0,64.0,1.0,0.0),1000,128)
        stream.update(pose,1).ok()
        assertIs<MirResult.Err>(stream.acquire(-1))
        val first = stream.settled()
        val image = first.graphics.draws.first().image
        assertEquals(250, image.width)
        val left = first.graphics.draws.first { it.xy[0] == 0f }
        assertEquals(768f, left.xy[2])
        assertEquals(192f / 250, left.uv!![2], .00001f)
        stream.finish(first, TileSubmission.Submitted).ok()
        stream.update(pose.copy(camera = pose.camera.copy(centerX = 501.0)),1).ok()
        val moved = stream.settled()
        assertSame(image, moved.graphics.draws.first().image)
        stream.finish(moved, TileSubmission.Submitted).ok()
        stream.close().ok()
    }

    @Test fun paintOnlyChangePreservesMissing() = runTest {
        var count = 0
        val layer = drawing.copy(reader = TileReader { _, _ -> count++; MirResult.Err(MirError.Missing) })
        val stream = openTileStream(backgroundScope, limits) {}.ok()
        stream.update(small, 1).ok()
        repeat(2) {
            stream.replace(listOf(layer.copy(paintRevision = it.toLong()))).ok()
            val frame = stream.settled()
            assertEquals(1, frame.missing)
            stream.finish(frame, TileSubmission.Submitted).ok()
        }
        assertEquals(1, count)
        stream.close().ok()
    }

    @Test fun temporaryScratchPressureIsNotTerminal() = runTest {
        val layer = drawing.copy(reader = TileReader { _, _ -> awaitCancellation() },
            cost = TileCost(32, limits.maxWorkingBytes, 0))
        val stream = openTileStream(backgroundScope, limits.copy(maxQueued = 1)) {}.ok()
        stream.replace(listOf(layer)).ok()
        stream.update(view, 1).ok()
        val frame = stream.acquire(0).ok()
        assertTrue(frame.pending)
        assertFalse(frame.limited)
        stream.finish(frame, TileSubmission.Dropped).ok()
        stream.close().ok()
    }

    @Test fun overviewDrainsWithOneWaitingSlotAndTwoEncodedSlots() = runTest {
        val calls = mutableSetOf<TileAddress>()
        val layer = drawing.copy(
            levels = listOf(TileLevel(13, 33L*512, 34L*512, 512, 512, 1.0/512)),
            coverage = listOf(SceneBounds(0.0,0.0,33.0,34.0)),
            cost = TileCost(1,0,0),
            reader = TileReader { address, _ ->
                check(calls.add(address))
                MirResult.Ok(byteArrayOf(1))
            },
            painter = solid,
        )
        val stream = openTileStream(backgroundScope, limits.copy(maxQueued = 1, maxEncodedBytes = 2)) {}.ok()
        stream.replace(listOf(layer)).ok()
        stream.update(SceneViewport(Camera(16.5,17.0,32.0,0.0),1080,2376),1).ok()
        withContext(Dispatchers.Default) { delay(1) }
        var result: TileFrame
        do {
            result = stream.acquire(0).ok()
            if (result.pending) {
                stream.finish(result, TileSubmission.Submitted).ok()
                delay(1)
            }
        } while (result.pending)
        assertFalse(result.limited)
        assertEquals(0, result.failed)
        assertEquals(1122, calls.size)
        assertEquals(25, result.graphics.draws.size)
        stream.finish(result, TileSubmission.Submitted).ok()
        stream.close().ok()
    }

    @Test fun rejectUnconfinedOwner() = runTest {
        val owner = CoroutineScope(backgroundScope.coroutineContext + Dispatchers.Unconfined)
        assertIs<MirResult.Err>(openTileStream(owner, limits) {})
    }
}
