/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import bes.max.mir.MirError
import bes.max.mir.mirNativeAvailable
import bes.max.mir.graphics.*
import kotlinx.coroutines.*
import kotlin.test.*

class WindowFailureTest {
    private class Device(var canStop: Boolean) : SurfaceDevice {
        var stops = 0
        var starts = 0
        override fun start(): MirError? {
            starts++
            return null
        }
        override fun stop(): Boolean {
            stops++
            return canStop
        }
        override fun upload(slot: Int, image: TextureImage) = true
        override fun submit(frame: GraphicsFrame, slots: IntArray, atlas: Long) = true
    }

    @Test fun failedStopReachesClientBeforeReaderDrainAndInvalidation() = runBlocking {
        val old = Device(false)
        val replacement = Device(true)
        val window = SurfaceTarget(32, 32, old)
        val next = SurfaceTarget(32, 32, replacement)
        val lease = SurfaceLease()
        val events = mutableListOf<String>()
        val started = CompletableDeferred<Unit>()
        val owner = launch {
            window.runWindow({ events.add(it.toString()) }) { report ->
                suspend fun cancelPresentation() {
                    assertNull(lease.acquireWindow(window))
                    try {
                        lease.present(window, report) {
                            started.complete(Unit)
                            awaitCancellation()
                        }
                    } finally {
                        events.add("draining")
                        window.valid = false
                        lease.finish(window, report)
                    }
                }
                if (mirNativeAvailable()) {
                    withRenderer(surfaceTileLimits(), null, { fail(it.toString()) }) { cancelPresentation() }
                } else {
                    cancelPresentation()
                }
            }
        }
        withTimeout(5000) { started.await() }
        owner.cancelAndJoin()
        assertEquals(listOf(MirError.DriverFailure.toString(), "draining"), events)
        assertEquals(1, old.stops)
        assertEquals(MirError.DriverFailure, lease.acquireWindow(next))
        assertEquals(0, replacement.starts)
        old.canStop = true
        assertNull(lease.acquireWindow(next))
        assertEquals(3, old.stops)
        assertEquals(1, replacement.starts)
        assertTrue(lease.release(next))
        assertEquals(1, replacement.stops)
    }
}
