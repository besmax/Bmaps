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
import kotlin.test.*

class TileSurfaceTest {
    @Test fun leaseRetriesStopBeforeStartingAnotherGeneration() {
        var stops = 0
        var starts = 0
        val device = object : SurfaceDevice {
            override fun start(): MirError? { starts++; return null }
            override fun stop() = ++stops >= 3
            override fun upload(slot: Int, image: TextureImage) = true
            override fun submit(frame: GraphicsFrame, slots: IntArray, atlas: Long) = true
        }
        val lease = SurfaceLease()
        val first = SurfaceTarget(30, 20, device)
        val second = SurfaceTarget(30, 20, device)
        assertNull(lease.acquire(first))
        assertEquals(MirError.Busy, lease.acquire(second))
        first.valid = false
        assertFalse(lease.release(first))
        assertEquals(MirError.Busy, lease.acquire(second))
        assertNull(lease.acquire(second))
        assertTrue(lease.release(first))
        assertEquals(2, starts)
        assertEquals(3, stops)
        assertTrue(lease.release(second))
        assertEquals(4, stops)
    }

    @Test fun defaultLimitsFitPresenter() {
        val defaults = surfaceTileLimits()
        assertEquals(8L shl 20, defaults.maxUploadBytes)
        assertEquals(defaults, defaults.copy(maxUploadBytes = 16L shl 20).forSurface())
        assertEquals(512L, defaults.copy(maxUploadBytes = 512).forSurface().maxUploadBytes)
    }
}
