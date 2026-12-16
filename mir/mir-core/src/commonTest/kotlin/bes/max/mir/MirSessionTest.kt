/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart.UNDISPATCHED
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MirSessionTest {
    private val driver = RecordingDriver()
    private val session = MirSession(driver, eventCapacity = 2)
    private val token = object : SurfaceToken {}

    @Test
    fun alreadyCancelledOwnerStillDrainsBeforeDriverClose() = runTest {
        val release = CompletableDeferred<Unit>()
        val layer = LayerId("pending")
        session.setLayer(layer, gatedSource(release))
        val read = async(start = UNDISPATCHED) { driver.layers.getValue(layer).read("tile") }
        val close = async(start = UNDISPATCHED) {
            cancel()
            session.close()
        }
        try {
            assertFalse(close.isCompleted)
            assertTrue(driver.lifecycle.isEmpty())
        } finally {
            release.complete(Unit)
        }
        close.join()
        assertTrue(read.isCancelled)
        assertEquals(listOf("close"), driver.lifecycle)
    }

    @Test
    fun forwardsOneOrderedBatchAndReturnsTheDriverSnapshot() = runTest {
        val batch = listOf(
            CameraCommand.Set(Camera(10.25, -5.125, 3.5, 28.0)),
            CameraCommand.Pan(4.0, -7.0),
            CameraCommand.Pinch(-19.0, 3.5, 1.25),
            CameraCommand.Rotate(12.0, -6.0, -90.0),
        )
        assertEquals(MirResult.Ok(driver.camera), session.submit(batch, 57L))
        assertEquals(listOf(batch to 57L), driver.batches)
        assertEquals(MirResult.Ok(driver.camera), session.snapshot())
        driver.submitError = MirError.DriverFailure
        assertEquals(MirResult.Err(MirError.DriverFailure), session.submit(batch, 60L))
        session.close()
        assertEquals(listOf(MirEvent.CameraChanged(driver.camera)), session.events.toList())
    }

    @Test
    fun validatesWholeBatchBeforeDriverDispatch() {
        val bad = listOf(
            CameraCommand.Set(Camera(0.0, Double.NaN, 1.0, 0.0)),
            CameraCommand.Set(Camera(0.0, 0.0, 0.0, 0.0)),
            CameraCommand.Pan(Double.POSITIVE_INFINITY, 0.0),
            CameraCommand.Pinch(0.0, 1.0, -1.0),
            CameraCommand.Rotate(2.0, Double.NaN, 30.0),
        )
        for (command in bad) {
            assertEquals(MirResult.Err(MirError.InvalidArgument),
                session.submit(listOf(CameraCommand.Pan(1.0, 2.0), command), 0L))
        }
        assertEquals(MirResult.Err(MirError.InvalidArgument), session.submit(bad.take(0), -1L))
        assertTrue(driver.batches.isEmpty())
    }

    @Test
    fun surfacesCanBeReplacedAfterDetachAndEventsDropOldest() = runTest {
        assertEquals(MirResult.Err(MirError.InvalidArgument), session.attach(token, 0, 40))
        assertEquals(MirResult.Ok(Unit), session.attach(token, 80, 40))
        assertSame(token, driver.surfaces.single().first)
        assertEquals(Triple(token, 80, 40), driver.surfaces.single())
        assertEquals(MirResult.Err(MirError.AlreadyAttached), session.attach(token, 1, 1))
        assertEquals(MirResult.Ok(Unit), session.detach())
        assertEquals(MirResult.Err(MirError.Detached), session.detach())
        assertEquals(MirResult.Ok(Unit), session.attach(token, 12, 24))
        assertEquals(MirResult.Ok(Unit), session.close())
        assertEquals(MirResult.Ok(Unit), session.close())
        assertEquals(listOf(MirEvent.SurfaceDetached, MirEvent.SurfaceAttached), session.events.toList())
        assertEquals(listOf("attach", "detach", "attach", "close"), driver.lifecycle)
    }

    @Test
    fun ownerAndClosedChecksPrecedeDriverAccess() = runTest {
        suspend fun rejected(reason: MirError) {
            val expected = MirResult.Err(reason)
            assertEquals(expected, session.attach(token, 1, 1))
            assertEquals(expected, session.detach())
            assertEquals(expected, session.snapshot())
            assertEquals(expected, session.submit(listOf(CameraCommand.Pan(0.0, 0.0)), 1L))
            assertEquals(expected, session.setLayer(LayerId("raster"), null))
        }
        driver.owner = false
        rejected(MirError.WrongThread)
        assertEquals(MirResult.Err(MirError.WrongThread), session.close())
        driver.owner = true
        session.close()
        rejected(MirError.Closed)
        assertEquals(listOf("close"), driver.lifecycle)
        assertTrue(driver.layers.isEmpty())
        assertTrue(driver.batches.isEmpty())
    }

    @Test
    fun replacingAndRemovingByStableIdRetiresOldReads() = runTest {
        val started = CompletableDeferred<Unit>()
        val released = CompletableDeferred<Unit>()
        val key = LayerId("base")
        assertEquals(MirResult.Ok(Unit), session.setLayer(key, MirByteSource {
            started.complete(Unit)
            try { awaitCancellation() } finally { released.complete(Unit) }
        }))
        val old = driver.layers.getValue(key)
        val pending = async { old.read("a") }
        started.await()
        assertEquals(MirResult.Ok(Unit), session.setLayer(LayerId("base"), MirByteSource {
            if (it == "a") MirResult.Ok(byteArrayOf(3, 5)) else MirResult.Err(MirError.Missing)
        }))
        assertTrue(released.isCompleted)
        assertFailsWith<CancellationException> { pending.await() }
        assertEquals(MirResult.Err(MirError.StaleSource), old.read("a"))
        val current = driver.layers.getValue(key)
        assertContentEquals(byteArrayOf(3, 5), (current.read("a") as MirResult.Ok).value)
        assertEquals(MirResult.Err(MirError.Missing), current.read("b"))
        assertEquals(MirResult.Ok(Unit), session.setLayer(key, null))
        assertFalse(key in driver.layers)
        assertEquals(MirResult.Err(MirError.StaleSource), current.read("a"))
        session.close()
    }

    @Test
    fun callerCancellationPropagatesAndCloseDrainsBeforeDriverRelease() = runTest {
        val entered = kotlinx.coroutines.channels.Channel<Unit>(2)
        var finished = 0
        val key = LayerId("imagery")
        session.setLayer(key, MirByteSource {
            entered.send(Unit)
            try { awaitCancellation() } finally { finished++ }
        })
        val source = driver.layers.getValue(key)
        val first = async { source.read("1") }
        entered.receive()
        first.cancel()
        first.join()
        assertEquals(1, finished)
        val second = async { source.read("2") }
        entered.receive()
        driver.onClose = { assertEquals(2, finished) }
        session.close()
        assertFailsWith<CancellationException> { second.await() }
        assertEquals(MirResult.Err(MirError.StaleSource), source.read("2"))
    }

    @Test
    fun replacementOnlyBlocksCompetingLayerMutations() = runTest {
        val key = LayerId("base")
        val release = CompletableDeferred<Unit>()
        session.attach(token, 8, 8)
        session.setLayer(key, gatedSource(release))
        val old = driver.layers.getValue(key)
        val read = async(start = UNDISPATCHED) { old.read("tile") }
        val replace = async(start = UNDISPATCHED) { session.setLayer(key, null) }
        try {
            assertFalse(replace.isCompleted)
            assertEquals(MirResult.Err(MirError.Busy), session.setLayer(key, null))
            assertEquals(MirResult.Ok(Unit), session.detach())
            assertEquals(MirResult.Ok(Unit), session.attach(token, 16, 16))
            assertEquals(MirResult.Ok(driver.camera), session.snapshot())
            assertEquals(MirResult.Ok(driver.camera), session.submit(listOf(CameraCommand.Pan(1.0, 0.0)), 1L))
        } finally {
            release.complete(Unit)
        }
        assertEquals(MirResult.Ok(Unit), replace.await())
        assertFailsWith<CancellationException> { read.await() }
        session.close()
    }

    @Test
    fun closeDuringReplacementDrainsBothSourcesAndSharesTeardown() = runTest {
        val key = LayerId("base")
        val retiredRelease = CompletableDeferred<Unit>()
        val currentRelease = CompletableDeferred<Unit>()
        session.setLayer(key, gatedSource(retiredRelease))
        val old = driver.layers.getValue(key)
        val retiredRead = async(start = UNDISPATCHED) { old.read("old") }
        val replace = async(start = UNDISPATCHED) { session.setLayer(key, gatedSource(currentRelease)) }
        val current = driver.layers.getValue(key)
        val currentRead = async(start = UNDISPATCHED) { current.read("current") }
        val first = async(start = UNDISPATCHED) { session.close() }
        val second = async(start = UNDISPATCHED) { session.close() }
        try {
            assertFalse(first.isCompleted)
            assertFalse(second.isCompleted)
            assertEquals(MirResult.Err(MirError.Closed), session.snapshot())
            assertEquals(MirResult.Err(MirError.StaleSource), current.read("late"))
            first.cancel()
            retiredRelease.complete(Unit)
            assertEquals(MirResult.Ok(Unit), replace.await())
            testScheduler.runCurrent()
            assertFalse(first.isCompleted)
            assertFalse(second.isCompleted)
            assertTrue(driver.lifecycle.isEmpty())
        } finally {
            retiredRelease.complete(Unit)
            currentRelease.complete(Unit)
            currentRead.cancel()
        }
        assertFailsWith<CancellationException> { first.await() }
        assertEquals(MirResult.Ok(Unit), second.await())
        assertFailsWith<CancellationException> { retiredRead.await() }
        assertFailsWith<CancellationException> { currentRead.await() }
        assertEquals(MirResult.Ok(Unit), session.close())
        assertEquals(listOf("close"), driver.lifecycle)
    }

    @Test
    fun inlineCloseFromCancellationWaitsForRetiredRead() = runTest {
        val key = LayerId("base")
        val release = CompletableDeferred<Unit>()
        lateinit var close: Deferred<MirResult<Unit>>
        session.setLayer(key, MirByteSource {
            try {
                suspendCancellableCoroutine<Nothing> { continuation ->
                    continuation.invokeOnCancellation {
                        close = async(start = UNDISPATCHED) { session.close() }
                    }
                }
            } finally {
                withContext(NonCancellable) { release.await() }
            }
        })
        val old = driver.layers.getValue(key)
        val read = async(start = UNDISPATCHED) { old.read("tile") }
        val removal = async(start = UNDISPATCHED) { session.setLayer(key, null) }
        try {
            assertFalse(close.isCompleted)
            assertTrue(driver.lifecycle.isEmpty())
        } finally {
            release.complete(Unit)
        }
        assertEquals(MirResult.Ok(Unit), removal.await())
        assertEquals(MirResult.Ok(Unit), close.await())
        assertFailsWith<CancellationException> { read.await() }
        assertEquals(listOf("close"), driver.lifecycle)
    }

    @Test
    fun throwingSourceReturnsSourceFailureAndCanBeReplacedAndClosed() = runTest {
        val key = LayerId("base")
        session.setLayer(key, MirByteSource { error("read failed") })
        val old = driver.layers.getValue(key)
        assertEquals(MirResult.Err(MirError.SourceFailure), old.read("tile"))
        assertEquals(MirResult.Ok(Unit), session.setLayer(key, MirByteSource { MirResult.Err(MirError.Missing) }))
        assertEquals(MirResult.Err(MirError.StaleSource), old.read("tile"))
        assertEquals(MirResult.Ok(Unit), session.close())
    }

    @Test
    fun wrongThreadReadSkipsSourceAndAllowsOwnerReplacementAndClose() = runTest {
        val key = LayerId("base")
        var reads = 0
        session.setLayer(key, MirByteSource {
            reads++
            MirResult.Err(MirError.Missing)
        })
        val old = driver.layers.getValue(key)
        driver.owner = false
        assertEquals(MirResult.Err(MirError.WrongThread), old.read("tile"))
        assertEquals(0, reads)
        driver.owner = true
        assertEquals(MirResult.Ok(Unit), session.setLayer(key, MirByteSource { MirResult.Err(MirError.Missing) }))
        assertEquals(MirResult.Err(MirError.StaleSource), old.read("tile"))
        assertEquals(MirResult.Ok(Unit), session.close())
    }

    @Test
    fun negativeTimestampRejectsValidBatchBeforeDispatch() {
        val batch = listOf(CameraCommand.Pan(1.0, 0.0))
        assertEquals(MirResult.Err(MirError.InvalidArgument), session.submit(batch, -1L))
        assertTrue(driver.batches.isEmpty())
    }

    @Test
    fun alreadyCancelledReadSkipsSource() = runTest {
        val key = LayerId("base")
        var calls = 0
        session.setLayer(key, MirByteSource {
            calls++
            MirResult.Err(MirError.Missing)
        })
        val source = driver.layers.getValue(key)
        val read = async {
            cancel()
            assertFailsWith<CancellationException> { source.read("tile") }
        }
        read.join()
        assertEquals(0, calls)
        assertEquals(MirResult.Ok(Unit), session.close())
    }

    @Test
    fun failedAttachLeavesSessionDetachedWithoutEvent() = runTest {
        driver.attachError = MirError.DriverFailure
        assertEquals(MirResult.Err(MirError.DriverFailure), session.attach(token, 8, 8))
        assertEquals(MirResult.Err(MirError.Detached), session.detach())
        driver.attachError = null
        assertEquals(MirResult.Ok(Unit), session.attach(token, 8, 8))
        session.close()
        assertEquals(listOf(MirEvent.SurfaceAttached), session.events.toList())
    }

    @Test
    fun failedDetachKeepsSurfaceAttachedWithoutEvent() = runTest {
        session.attach(token, 8, 8)
        driver.detachError = MirError.DriverFailure
        assertEquals(MirResult.Err(MirError.DriverFailure), session.detach())
        assertEquals(MirResult.Err(MirError.AlreadyAttached), session.attach(token, 8, 8))
        driver.detachError = null
        assertEquals(MirResult.Ok(Unit), session.detach())
        session.close()
        assertEquals(listOf(MirEvent.SurfaceAttached, MirEvent.SurfaceDetached), session.events.toList())
    }

    @Test
    fun failedLayerReplacementPreservesOriginalSourceUntilClose() = runTest {
        val key = LayerId("base")
        session.setLayer(key, MirByteSource { MirResult.Err(MirError.Missing) })
        val original = driver.layers.getValue(key)
        driver.layerError = MirError.DriverFailure
        val result = session.setLayer(key, MirByteSource { MirResult.Ok(byteArrayOf(1)) })
        assertEquals(MirResult.Err(MirError.DriverFailure), result)
        assertSame(original, driver.layers.getValue(key))
        assertEquals(MirResult.Err(MirError.Missing), original.read("tile"))
        session.close()
        assertEquals(MirResult.Err(MirError.StaleSource), original.read("tile"))
    }

    @Test
    fun cancelledReplacementStillDrainsBeforeAllowingAnotherMutation() = runTest {
        val key = LayerId("base")
        val release = CompletableDeferred<Unit>()
        session.setLayer(key, gatedSource(release))
        val old = driver.layers.getValue(key)
        val read = async(start = UNDISPATCHED) { old.read("tile") }
        val replacement = async(start = UNDISPATCHED) {
            session.setLayer(key, MirByteSource { MirResult.Err(MirError.Missing) })
        }
        try {
            testScheduler.runCurrent()
            replacement.cancel()
            testScheduler.runCurrent()
            assertFalse(replacement.isCompleted)
            assertEquals(MirResult.Err(MirError.Busy), session.setLayer(key, null))
        } finally {
            release.complete(Unit)
        }
        assertFailsWith<CancellationException> { replacement.await() }
        assertFailsWith<CancellationException> { read.await() }
        assertEquals(MirResult.Err(MirError.Missing), driver.layers.getValue(key).read("tile"))
        assertEquals(MirResult.Ok(Unit), session.setLayer(key, null))
        session.close()
    }

    @Test
    fun closeWaitsForCleanupOnSourceDispatcher() = runTest {
        val key = LayerId("base")
        val entered = CompletableDeferred<Unit>()
        val cleaning = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        session.setLayer(key, MirByteSource {
            withContext(Dispatchers.Default) {
                entered.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        cleaning.complete(Unit)
                        release.await()
                        finished.complete(Unit)
                    }
                }
            }
        })
        val source = driver.layers.getValue(key)
        val read = async { source.read("tile") }
        entered.await()
        driver.onClose = { assertTrue(finished.isCompleted) }
        val close = async(start = UNDISPATCHED) { session.close() }
        try {
            cleaning.await()
            assertFalse(close.isCompleted)
            assertTrue(driver.lifecycle.isEmpty())
        } finally {
            release.complete(Unit)
        }
        assertEquals(MirResult.Ok(Unit), close.await())
        assertFailsWith<CancellationException> { read.await() }
    }

    private fun gatedSource(release: CompletableDeferred<Unit>) = MirByteSource {
        try {
            awaitCancellation()
        } finally {
            withContext(NonCancellable) { release.await() }
        }
    }

    private class RecordingDriver : MirDriver {
        var owner = true
        val camera = CameraSnapshot(1, 9L, Camera(123.25, 45.75, 4.0, 32.0), 57L)
        val batches = mutableListOf<Pair<List<CameraCommand>, Long>>()
        val surfaces = mutableListOf<Triple<SurfaceToken, Int, Int>>()
        val lifecycle = mutableListOf<String>()
        val layers = mutableMapOf<LayerId, MirByteSource>()
        var submitError: MirError? = null
        var attachError: MirError? = null
        var detachError: MirError? = null
        var layerError: MirError? = null
        var onClose = {}
        override fun isOwnerThread() = owner
        override fun snapshot() = MirResult.Ok(camera)
        override fun attach(token: SurfaceToken, width: Int, height: Int): MirResult<Unit> {
            attachError?.let { return MirResult.Err(it) }
            lifecycle += "attach"
            surfaces += Triple(token, width, height)
            return MirResult.Ok(Unit)
        }
        override fun detach(): MirResult<Unit> {
            detachError?.let { return MirResult.Err(it) }
            lifecycle += "detach"
            return MirResult.Ok(Unit)
        }
        override fun submit(commands: List<CameraCommand>, timestampNanos: Long): MirResult<CameraSnapshot> {
            batches += commands.toList() to timestampNanos
            return submitError?.let { MirResult.Err(it) } ?: MirResult.Ok(camera)
        }
        override fun setLayer(id: LayerId, source: MirByteSource?): MirResult<Unit> {
            layerError?.let { return MirResult.Err(it) }
            if (source == null) layers.remove(id) else layers[id] = source
            return MirResult.Ok(Unit)
        }
        override fun close() {
            onClose()
            lifecycle += "close"
        }
    }
}
