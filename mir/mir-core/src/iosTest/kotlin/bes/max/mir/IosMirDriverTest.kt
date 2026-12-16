/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

class IosMirDriverTest {
    private fun <T> MirResult<T>.value(): T = assertIs<MirResult.Ok<T>>(this).value

    @OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.native.runtime.NativeRuntimeApi::class)
    @Test
    fun surfaceIsReleasedOnDetachAndClose() {
        val driver = IosMirDriver.create().value()
        fun attach(): kotlin.native.ref.WeakReference<SurfaceToken> {
            val token = object : SurfaceToken {}
            driver.attach(token, 64, 64).value()
            return kotlin.native.ref.WeakReference(token)
        }
        // Keep the temporary strong reference out of the frame that verifies reclamation.
        fun verifyRetention(first: kotlin.native.ref.WeakReference<SurfaceToken>) {
            kotlin.native.runtime.GC.collect()
            kotlin.test.assertNotNull(first.get())
        }
        try {
            val first = attach()
            verifyRetention(first)
            driver.detach().value()
            val second = attach()
            driver.close()
            kotlin.native.runtime.GC.collect()
            kotlin.test.assertNull(first.get())
            kotlin.test.assertNull(second.get())
        } finally {
            driver.close()
        }
    }

    @Test
    fun directCallsCheckOwnerBeforeClosedState() = runBlocking {
        val driver = IosMirDriver.create().value()
        fun verify(error: MirError) {
            val expected = MirResult.Err(error)
            assertEquals(expected, driver.snapshot())
            assertEquals(expected, driver.attach(object : SurfaceToken {}, 64, 64))
            assertEquals(expected, driver.detach())
            assertEquals(expected, driver.setLayer(LayerId("test"), null))
            assertEquals(expected, driver.submit(listOf(CameraCommand.Pan(1.0, 0.0)), 1))
        }
        try {
            withContext(Dispatchers.Default) { verify(MirError.WrongThread) }
        } finally {
            driver.close()
        }
        verify(MirError.Closed)
        withContext(Dispatchers.Default) { verify(MirError.WrongThread) }
        driver.close()
    }

    @Test
    fun closeDuringReadTakesPriorityOverStaleRegistration() = runBlocking {
        val driver = IosMirDriver.create().value()
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val resume = kotlinx.coroutines.CompletableDeferred<Unit>()
        val id = LayerId("pending")
        driver.setLayer(id, MirByteSource {
            entered.complete(Unit)
            resume.await()
            MirResult.Ok(byteArrayOf(1))
        }).value()
        val old = async { driver.readBuffer(id, "tile") }
        entered.await()
        driver.close()
        resume.complete(Unit)
        assertEquals(MirResult.Err(MirError.Closed), old.await())
    }

    @Test
    fun bufferReleaseSerializesWithWorkerReads() = runBlocking {
        val expected = ByteArray(4096) { it.toByte() }
        val buffer = IosMirBuffer.copy(expected).value()
        val reader = async(Dispatchers.Default) {
            runCatching { buffer.bytes() }
        }
        withContext(Dispatchers.Default) { buffer.close() }
        reader.await().fold(
            onSuccess = { assertContentEquals(expected, it) },
            onFailure = { assertIs<IllegalStateException>(it) },
        )
        kotlin.test.assertFailsWith<IllegalStateException> { buffer.bytes() }
        buffer.close()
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
    fun registrationIdentitySurvivesReuseOfSourceInstance() = runBlocking {
        val driver = IosMirDriver.create().value()
        val id = LayerId("same")
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val resume = kotlinx.coroutines.CompletableDeferred<Unit>()
        val source = MirByteSource {
            entered.complete(Unit)
            resume.await()
            MirResult.Ok(byteArrayOf(42))
        }
        try {
            driver.setLayer(id, source).value()
            val old = async { driver.readBuffer(id, "tile") }
            entered.await()
            driver.setLayer(id, null).value()
            driver.setLayer(id, source).value()
            resume.complete(Unit)
            val result = old.await()
            if (result is MirResult.Ok) result.value.close()
            assertEquals(MirResult.Err(MirError.StaleSource), result)
        } finally {
            resume.complete(Unit)
            driver.close()
        }
    }

    @Test
    fun factoryOwnerAndSurfaceLifecycle() = runBlocking {
        val session = createMirSession().value()
        val token = object : SurfaceToken {}
        try {
            assertEquals(MirResult.Err(MirError.WrongThread), withContext(Dispatchers.Default) { session.close() })
            session.attach(token, 320, 240).value()
            assertEquals(MirResult.Err(MirError.AlreadyAttached), session.attach(token, 1, 1))
            session.detach().value()
            session.attach(token, 640, 480).value()
        } finally {
            session.close().value()
        }
        session.close().value()
        assertEquals(MirResult.Err(MirError.Closed), session.snapshot())
    }

    @Test
    fun orderedCameraBatchPublishesOnceAndRejectsOverflowAtomically() = runBlocking {
        val session = createMirSession().value()
        try {
            assertEquals(CameraSnapshot(1, 0, Camera(0.0, 0.0, 1.0, 0.0), 0), session.snapshot().value())
            val commands = listOf(
                CameraCommand.Set(Camera(-2.25, 4.5, 2.0, 0.0)),
                CameraCommand.Pan(2.0, -4.0),
                CameraCommand.Pinch(4.0, 0.0, 2.0),
                CameraCommand.Rotate(0.0, 4.0, 90.0),
            )
            val expected = CameraSnapshot(1, 1, Camera(-3.25, 7.5, 4.0, 90.0), 91)
            assertEquals(expected, session.submit(commands, 91).value())
            for (bad in listOf(CameraCommand.Set(Camera(Long.MAX_VALUE.toDouble(), 0.0, 1.0, 0.0)),
                               CameraCommand.Pinch(0.0, 0.0, Double.MAX_VALUE))) {
                assertEquals(MirResult.Err(MirError.InvalidArgument),
                    session.submit(listOf(CameraCommand.Pan(1.0, 0.0), bad), 92))
                assertEquals(expected, session.snapshot().value())
            }
        } finally {
            session.close().value()
        }
    }

    @Test
    fun layerReadsCopyOwnedBytesAndRespectReplacementRemovalAndClose() = runBlocking {
        val driver = IosMirDriver.create().value()
        val session = MirSession(driver)
        val id = LayerId("石\u0000one")
        val prefix = LayerId("石")
        val bytes = byteArrayOf(-1, 0, 64)
        val first = MirByteSource { MirResult.Ok(bytes) }
        try {
            session.setLayer(id, first).value()
            session.setLayer(prefix, MirByteSource { MirResult.Ok(byteArrayOf(7)) }).value()
            val buffer = driver.readBuffer(id, "tile").value()
            try {
                bytes.fill(1)
                session.setLayer(id, MirByteSource { MirResult.Ok(byteArrayOf()) }).value()
                val empty = driver.readBuffer(id, "tile").value()
                try {
                    assertContentEquals(byteArrayOf(), empty.bytes())
                } finally {
                    empty.close()
                }
                session.setLayer(id, null).value()
                assertEquals(MirResult.Err(MirError.Missing), driver.readBuffer(id, "tile"))
                val remaining = driver.readBuffer(prefix, "tile").value()
                try {
                    assertContentEquals(byteArrayOf(7), remaining.bytes())
                } finally {
                    remaining.close()
                }
                session.close().value()
                assertContentEquals(byteArrayOf(-1, 0, 64), buffer.bytes())
            } finally {
                buffer.close()
                buffer.close()
            }
        } finally {
            session.close().value()
        }
    }
}
