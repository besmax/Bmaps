/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import bes.max.mir.MirError
import bes.max.mir.graphics.*
import kotlinx.coroutines.*
import kotlin.test.*

class WindowShutdownTest {
    private class Device(var stoppingSucceeds: Boolean) : SurfaceDevice {
        var stops = 0
        override fun start(): MirError? = null
        override fun stop(): Boolean {
            stops++
            return stoppingSucceeds
        }
        override fun upload(slot: Int, image: TextureImage) = true
        override fun submit(frame: GraphicsFrame, slots: IntArray, atlas: Long) = true
    }

    @Test fun failedDetachIsReportedOnceAndCannotEnterTheBusyLoop() {
        val device = Device(false)
        val window = SurfaceTarget(32, 32, device)
        val next = SurfaceTarget(32, 32, device)
        val lease = SurfaceLease()
        val errors = mutableListOf<MirError>()
        assertNull(lease.acquire(window))
        lease.present(window, { errors.add(it) }) {
            lease.finish(window) { errors.add(it) }
            null
        }
        assertEquals(1, device.stops)
        assertEquals(listOf(MirError.DriverFailure), errors)
        assertEquals(MirError.DriverFailure, lease.acquireWindow(next))
        device.stoppingSucceeds = true
        assertNull(lease.acquireWindow(next))
        assertTrue(lease.release(next))
    }

    @Test fun cancellationStopsTheWindowBeforeCancellingTheReader() = runBlocking {
        val lease = SurfaceLease()
        val device = Device(true)
        val window = SurfaceTarget(32, 32, device)
        val reading = CompletableDeferred<Unit>()
        var stopsAtCancellation = 0
        val owner = launch {
            withStreamOwner { scope ->
                assertNull(lease.acquire(window))
                lease.present(window, { fail(it.toString()) }) {
                    scope.launch {
                        try {
                            reading.complete(Unit)
                            awaitCancellation()
                        } finally {
                            stopsAtCancellation = device.stops
                        }
                    }
                    awaitCancellation()
                }
            }
        }
        withTimeout(5000) { reading.await() }
        owner.cancelAndJoin()
        assertEquals(1, stopsAtCancellation)
    }
}
