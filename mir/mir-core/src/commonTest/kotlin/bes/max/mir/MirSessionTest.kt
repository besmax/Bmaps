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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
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

    private class RecordingDriver : MirDriver {
        var owner = true
        val camera = CameraSnapshot(1, 9L, Camera(123.25, 45.75, 4.0, 32.0), 57L)
        val batches = mutableListOf<Pair<List<CameraCommand>, Long>>()
        val surfaces = mutableListOf<Triple<SurfaceToken, Int, Int>>()
        val lifecycle = mutableListOf<String>()
        val layers = mutableMapOf<LayerId, MirByteSource>()
        var submitError: MirError? = null
        var onClose = {}
        override fun isOwnerThread() = owner
        override fun snapshot() = MirResult.Ok(camera)
        override fun attach(token: SurfaceToken, width: Int, height: Int): MirResult<Unit> {
            lifecycle += "attach"
            surfaces += Triple(token, width, height)
            return MirResult.Ok(Unit)
        }
        override fun detach(): MirResult<Unit> {
            lifecycle += "detach"
            return MirResult.Ok(Unit)
        }
        override fun submit(commands: List<CameraCommand>, timestampNanos: Long): MirResult<CameraSnapshot> {
            batches += commands.toList() to timestampNanos
            return submitError?.let { MirResult.Err(it) } ?: MirResult.Ok(camera)
        }
        override fun setLayer(id: LayerId, source: MirByteSource?): MirResult<Unit> {
            if (source == null) layers.remove(id) else layers[id] = source
            return MirResult.Ok(Unit)
        }
        override fun close() {
            onClose()
            lifecycle += "close"
        }
    }
}
