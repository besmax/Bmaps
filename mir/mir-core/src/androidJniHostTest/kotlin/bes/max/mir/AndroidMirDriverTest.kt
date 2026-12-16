/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import java.lang.ref.WeakReference
import java.util.concurrent.FutureTask
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AndroidMirDriverTest {
    private fun <T> MirResult<T>.value(): T = (this as MirResult.Ok<T>).value

    private fun <T> onWorker(action: () -> T): T = FutureTask(action).also { Thread(it).start() }.get()

    @Test
    fun realSessionKeepsTheWorldMarkerAtTheGestureCentroid() = runBlocking {
        val session = createMirSession().value()
        try {
            val gesture = listOf(CameraCommand.Pinch(48.0, 0.0, 2.0), CameraCommand.Rotate(48.0, 0.0, 90.0))
            val anchored = session.submit(gesture, 10).value().camera
            assertEquals(48.0, anchored.centerX, 1e-10)
            assertEquals(24.0, anchored.centerY, 1e-10)
            val moved = session.submit(listOf(CameraCommand.Pan(6.0, -8.0)), 20).value().camera
            assertEquals(54.0, moved.centerY * moved.pixelsPerUnit, 1e-10)
            assertEquals(-8.0, (48.0 - moved.centerX) * moved.pixelsPerUnit, 1e-10)
        } finally {
            session.close().value()
        }
    }

    @Test
    fun tinyNegativeCenterRoundsToCanonicalOrigin() = runBlocking {
        val session = createMirSession().value()
        try {
            val command = CameraCommand.Set(Camera(-1e-20, -1e-18, 1.0, 0.0))
            val snapshot = session.submit(listOf(command), 1).value()
            assertEquals(Camera(0.0, 0.0, 1.0, 0.0), snapshot.camera)
            assertEquals(snapshot, session.snapshot().value())
        } finally {
            session.close().value()
        }
    }

    @Test
    fun factoryCreatesIndependentOwnerConfinedSessions() = runBlocking {
        val session = createMirSession().value()
        val second = createMirSession().value()
        val original = CameraSnapshot(1, 0, Camera(0.0, 0.0, 1.0, 0.0), 0)
        assertEquals(original, session.snapshot().value())
        assertEquals(MirResult.Err(MirError.WrongThread), onWorker { session.snapshot() })
        assertEquals(MirResult.Err(MirError.WrongThread), onWorker { runBlocking { session.close() } })
        val time = 9007199254740993L
        val commands = listOf(
            CameraCommand.Set(Camera(-2.25, 4.5, 2.0, 0.0)),
            CameraCommand.Pan(2.0, -4.0),
            CameraCommand.Pinch(4.0, 0.0, 2.0),
            CameraCommand.Rotate(0.0, 4.0, 90.0),
        )
        val expected = CameraSnapshot(1, 1, Camera(-3.25, 7.5, 4.0, 90.0), time)
        assertEquals(expected, session.submit(commands, time).value())
        val overflow = listOf(CameraCommand.Pan(7.0, 8.0), CameraCommand.Set(Camera(1e40, 0.0, 1.0, 0.0)))
        assertEquals(MirResult.Err(MirError.InvalidArgument), session.submit(overflow, time))
        assertEquals(expected, session.snapshot().value())
        assertEquals(original, second.snapshot().value())
        session.close().value()
        session.close().value()
        assertEquals(MirResult.Err(MirError.Closed), session.snapshot())
        second.close().value()
    }

    private fun attach(session: MirSession): WeakReference<SurfaceToken> {
        val token = object : SurfaceToken {}
        session.attach(token, 64, 32).value()
        return WeakReference(token)
    }

    private fun assertReleased(reference: WeakReference<SurfaceToken>) {
        repeat(100) {
            System.gc()
            if (reference.get() == null) return
            Thread.sleep(10)
        }
        assertNull(reference.get())
    }

    @Test
    fun surfaceIsOwnedUntilSuccessfulDetachOrClose() = runBlocking {
        val session = createMirSession().value()
        val attached = attach(session)
        assertEquals(MirResult.Err(MirError.AlreadyAttached), session.attach(object : SurfaceToken {}, 1, 1))
        System.gc()
        assertNotNull(attached.get())
        session.detach().value()
        assertReleased(attached)
        val again = attach(session)
        session.close().value()
        assertReleased(again)
    }

    @Test
    fun layerReadsTransferIndependentBuffersAndReleaseOnAnyThread() = runBlocking {
        val driver = AndroidMirDriver.create().value()
        val session = MirSession(driver)
        val id = LayerId("maps\u0000🗺")
        val src = byteArrayOf(0, -1, 3)
        session.setLayer(id) { key ->
            assertEquals("z/x/y", key)
            MirResult.Ok(src)
        }.value()
        val buffer = driver.readLayer(id, "z/x/y").value()
        src.fill(22)
        session.setLayer(id) { MirResult.Ok(byteArrayOf()) }.value()
        val empty = driver.readLayer(id, "").value()
        assertContentEquals(byteArrayOf(), empty.bytes().value())
        empty.close()
        session.setLayer(id, null).value()
        assertEquals(MirResult.Err(MirError.Missing), driver.readLayer(id, ""))
        session.close().value()
        onWorker {
            assertContentEquals(byteArrayOf(0, -1, 3), buffer.bytes().value())
            buffer.close()
            buffer.close()
            assertEquals(MirResult.Err(MirError.Closed), buffer.bytes())
        }
    }
}
