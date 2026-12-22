/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.render.AndroidMirRenderer
import bes.max.bmaps.core.mapengine.render.AndroidMirStatus
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.MirSurfaceSession
import bes.max.bmaps.core.mapengine.render.MirSurfaceStart
import bes.max.bmaps.core.mapengine.render.MirSurfaceUpdate
import bes.max.bmaps.core.mapengine.graphics.packMirPremultipliedPixels
import bes.max.mir.recovery.RendererBackend
import bes.max.mir.recovery.RendererImplementation
import bes.max.mir.recovery.RendererLaunch
import bes.max.mir.recovery.RendererPlatform
import bes.max.mir.recovery.RendererRecovery
import bes.max.mir.recovery.RendererStore
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class AndroidMirRendererTest {
    @Test fun foreignOwnerRetriesAreFiniteAndResetOnSuccessfulAcquireOrSessionChange() {
        val surface = MirSurfaceSession()
        surface.update(1)
        val busy = MirSurfaceStart.Busy(false)
        repeat(8) { assertTrue(surface.allowRetry(busy)) }
        assertFalse(surface.allowRetry(busy))
        assertTrue(surface.allowRetry(MirSurfaceStart.Busy(true)))
        surface.acquired()
        repeat(8) { assertTrue(surface.allowRetry(busy)) }
        assertFalse(surface.allowRetry(busy))
        surface.update(2)
        assertTrue(surface.allowRetry(busy))
    }

    @Test fun idleFramesSleepButStagingReplacementAndLifecycleWakeTheSurface() {
        val surface = MirSurfaceSession()
        val frame = MirGraphicsFrame(40, 30, emptyList())
        val changed = frame.copy()
        assertEquals(MirSurfaceUpdate.Render, surface.update(1, frame, null, null))
        repeat(120) {
            assertEquals(MirSurfaceUpdate.Ignore, surface.update(1, frame, frame, frame))
        }
        // A staged page still needs another submission. A new frame may supersede a pending one.
        assertEquals(MirSurfaceUpdate.Render, surface.update(1, frame, frame, changed))
        assertEquals(MirSurfaceUpdate.Render, surface.update(1, frame, changed, frame))
        assertEquals(MirSurfaceUpdate.Render, surface.update(1, changed, frame, frame))
        assertEquals(MirSurfaceUpdate.Render, surface.update(2, frame, frame, frame))
        assertEquals(MirSurfaceUpdate.Clear, surface.update(2, null, frame, frame))
        assertEquals(MirSurfaceUpdate.Ignore, surface.update(2, null, null, null))
        assertEquals(MirSurfaceUpdate.Render, surface.update(2, frame, null, null))
    }

    @Test fun failedSessionSuppressesRenderingUntilAReplacementArrives() {
        val surface = MirSurfaceSession()
        assertEquals(MirSurfaceUpdate.Render, surface.update(1))
        var reports = 0
        val report = assertNotNull(surface.fail { reports++ })
        assertFalse(surface.canRender)
        assertEquals(MirSurfaceUpdate.Ignore, surface.update(1))
        assertNull(surface.fail { reports++ })
        report()
        report()
        assertEquals(1, reports)
        assertEquals(MirSurfaceUpdate.Clear, surface.update(null))
        assertEquals(MirSurfaceUpdate.Ignore, surface.update(1))
        assertEquals(MirSurfaceUpdate.Render, surface.update(2))
        assertTrue(surface.canRender)
    }

    @Test fun delayedFailureOnlyReportsForItsOriginalPresentation() {
        val surface = MirSurfaceSession()
        surface.update(1)
        val stale = assertNotNull(surface.fail { error("Replaced session reported a failure") })
        surface.update(2)
        var reports = 0
        val current = assertNotNull(surface.fail { reports++ })
        stale()
        current()
        assertEquals(1, reports)
        surface.update(3)
        val detached = assertNotNull(surface.fail { error("Detached surface reported a failure") })
        surface.update(null)
        detached()
    }

    @Test fun healthyResizeRendersDirectlyAndDetachingClearsOnce() {
        val surface = MirSurfaceSession()
        assertEquals(MirSurfaceUpdate.Ignore, surface.update(null))
        assertEquals(MirSurfaceUpdate.Render, surface.update(10))
        assertEquals(MirSurfaceUpdate.Render, surface.update(11))
        assertEquals(MirSurfaceUpdate.Clear, surface.update(null))
        assertFalse(surface.canRender)
        assertEquals(MirSurfaceUpdate.Ignore, surface.update(null))
        assertEquals(MirSurfaceUpdate.Render, surface.update(12))
    }

    @Test fun overlappingViewsRetryOnReleaseAndDetachedWaitersStayIdle() = runTest {
        val renderer = AndroidMirRenderer(recovery()) { AndroidMirStatus.OK }
        fun start(id: Long) = renderer.start { _, output ->
            output[0] = id
            AndroidMirStatus.OK
        }
        assertEquals(MirSurfaceStart.Started(11L), start(11))
        val busy = assertIs<MirSurfaceStart.Busy>(start(12))
        assertTrue(busy.waitForOwner)
        var retries = 0
        renderer.availability.retry(this, busy) { error("Detached surface retried") }.cancel()
        val waiting = renderer.availability.retry(this, busy) {
            retries++
            assertEquals(MirSurfaceStart.Started(12L), start(12))
        }
        testScheduler.advanceUntilIdle()
        assertEquals(0, retries)
        assertTrue(renderer.stop(11))
        waiting.join()
        assertEquals(1, retries)
        assertTrue(renderer.stop(12))
    }

    @Test fun explicitDriversStayOnVulkanAcrossSurfaceReplacementAndNeverRetryGles() {
        for (driver in listOf(RendererImplementation.Direct, RendererImplementation.Bgfx)) {
            val policy = recovery(directAvailable = driver == RendererImplementation.Direct)
            val renderer = AndroidMirRenderer(policy, driver) { AndroidMirStatus.OK }
            val attempts = mutableListOf<Pair<RendererImplementation, RendererBackend>>()
            fun start(status: Int) = renderer.start { attempt, output ->
                attempts += attempt.implementation to attempt.backend
                if (status == AndroidMirStatus.OK) output[0] = 17
                status
            }

            assertEquals(MirSurfaceStart.Started(17L), start(AndroidMirStatus.OK))
            assertTrue(renderer.stop(17))
            assertEquals(MirSurfaceStart.Failed, start(AndroidMirStatus.INIT))
            assertEquals(List(2) { driver to RendererBackend.Vulkan }, attempts)
            assertTrue(policy.effectiveSafe)
        }
    }

    @Test fun unavailableDirectDriverCannotStartBgfx() {
        val renderer = AndroidMirRenderer(recovery(), RendererImplementation.Direct) { AndroidMirStatus.OK }
        assertEquals(MirSurfaceStart.Failed, renderer.start { _, _ -> error("Unexpected native startup") })
    }

    @Test fun startupPersistsDistinctTokensAndRetriesVulkanFailureWithGles() {
        val store = MemoryStore()
        val recovery = recovery(store)
        val renderer = AndroidMirRenderer(recovery) { AndroidMirStatus.OK }
        val attempted = mutableListOf<RendererBackend>()
        val tokens = mutableSetOf<String>()

        val owner = renderer.start { attempt, output ->
            attempted += attempt.backend
            assertTrue(tokens.add(attempt.token))
            assertEquals(attempt.token, store.published)
            if (attempt.backend == RendererBackend.Vulkan) AndroidMirStatus.INIT else {
                output[0] = 17
                AndroidMirStatus.OK
            }
        }

        assertEquals(MirSurfaceStart.Started(17L), owner)
        assertEquals(listOf(RendererBackend.Vulkan, RendererBackend.Gles), attempted)
        assertTrue(renderer.stop(17))
    }

    @Test fun stopFailureRetainsTheOwnerAndBlocksReplacementUntilTeardown() {
        val recovery = recovery()
        var canStop = false
        val stopped = mutableListOf<Long>()
        val renderer = AndroidMirRenderer(recovery) { owner ->
            stopped += owner
            if (canStop) AndroidMirStatus.OK else AndroidMirStatus.BUSY
        }
        val owner = renderer.start { _, output ->
            output[0] = 11
            AndroidMirStatus.OK
        }
        val attempt = recovery.active
        assertEquals(MirSurfaceStart.Started(11L), owner)
        assertEquals(MirSurfaceStart.Busy(true), renderer.start { _, _ -> error("An active surface owns bgfx") })
        assertFalse(renderer.stop(12))
        assertFalse(renderer.stop(11))
        assertEquals(MirSurfaceStart.Busy(false), renderer.start { _, _ -> error("Teardown must succeed first") })
        assertEquals(attempt, recovery.active)

        canStop = true
        val replacement = renderer.start { _, output ->
            output[0] = 12
            AndroidMirStatus.OK
        }
        assertEquals(MirSurfaceStart.Started(12L), replacement)
        assertEquals(listOf(11L, 11L, 11L), stopped)
    }

    @Test fun nativeContentionDoesNotExhaustRecoveryButRuntimeResourceFailureDoes() {
        val recovery = recovery()
        val renderer = AndroidMirRenderer(recovery) { AndroidMirStatus.OK }
        assertEquals(MirSurfaceStart.Busy(false), renderer.start { _, _ -> AndroidMirStatus.BUSY })
        assertFalse(recovery.effectiveSafe)
        val owner = renderer.start { _, output ->
            output[0] = 23
            AndroidMirStatus.OK
        }
        assertEquals(MirSurfaceStart.Started(23L), owner)
        assertTrue(renderer.stop(23, AndroidMirStatus.RESOURCES))
        assertTrue(recovery.effectiveSafe)
        assertEquals(MirSurfaceStart.Failed, renderer.start { _, _ -> error("Recovery selected safe mode") })
    }

    @Test fun packedPixelsArePremultipliedRgbaInTopToBottomOrder() {
        val pixels = intArrayOf(0x80402010.toInt(), 0x00ffffff, 0xffff8201.toInt(), 0x010000ff)
        assertContentEquals(
            byteArrayOf(32, 16, 8, -128, 0, 0, 0, 0, -1, -126, 1, -1, 0, 0, 1, 1),
            packMirPremultipliedPixels(pixels),
        )
    }

    private fun recovery(store: MemoryStore = MemoryStore(), directAvailable: Boolean = false) = RendererRecovery(
        store, RendererPlatform.Android30Plus, RendererLaunch("test", 10, "bmaps", 100), null, emptyList(),
        directAvailable = directAvailable,
    )

    private class MemoryStore : RendererStore {
        var published: String? = null
        private var value: String? = null

        override fun read(): String? = value

        override fun write(state: String): Boolean {
            value = state
            return true
        }

        override fun publishAttempt(token: String) {
            published = token
        }
    }
}
