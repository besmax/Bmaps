/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import bes.max.mir.recovery.RendererAttempt
import bes.max.mir.recovery.RendererBackend
import bes.max.mir.recovery.RendererImplementation
import bes.max.mir.recovery.RendererRecovery

// Matches mir/bgfx_coordinator.h.
internal object AndroidMirStatus {
    const val OK = 0
    const val BUSY = 2
    const val LIMIT = 5
    const val INIT = 6
    const val RESOURCES = 7
    const val UNSUPPORTED = 8
    const val IO = 9
}

/** Process owner. All calls run on the Android UI thread. */
internal class AndroidMirRenderer(
    private val recovery: RendererRecovery,
    private val driver: RendererImplementation? = null,
    private val stopNative: (Long) -> Int,
) {
    private class Running(val owner: Long, val attempt: RendererAttempt) {
        var stopping = false
        var exhaust = false
    }

    private var running: Running? = null
    val availability = MirSurfaceAvailability()

    fun start(startNative: (RendererAttempt, LongArray) -> Int): MirSurfaceStart<Long> {
        running?.let {
            if (!it.stopping) return MirSurfaceStart.Busy(waitForOwner = true)
            if (!finishStop(it)) return MirSurfaceStart.Busy(waitForOwner = false)
        }

        var decision = recovery.begin(
            forced = if (driver == null) null else RendererBackend.Vulkan,
            implementation = driver,
        )
        while (decision is RendererAttempt) {
            val output = LongArray(1)
            when (startNative(decision, output)) {
                AndroidMirStatus.OK -> {
                    val owner = output[0]
                    if (owner == 0L) break
                    running = Running(owner, decision)
                    return MirSurfaceStart.Started(owner)
                }
                AndroidMirStatus.INIT, AndroidMirStatus.RESOURCES -> {
                    decision = recovery.recover(decision)
                }
                AndroidMirStatus.BUSY -> {
                    recovery.cancel(decision)
                    return MirSurfaceStart.Busy(waitForOwner = false)
                }
                else -> break
            }
        }
        if (decision is RendererAttempt) recovery.exhaust(decision)
        return MirSurfaceStart.Failed
    }

    fun stop(owner: Long, failure: Int = AndroidMirStatus.OK): Boolean {
        val active = running?.takeIf { it.owner == owner } ?: return false
        active.stopping = true
        when (failure) {
            AndroidMirStatus.LIMIT, AndroidMirStatus.INIT, AndroidMirStatus.RESOURCES,
            AndroidMirStatus.UNSUPPORTED, AndroidMirStatus.IO -> active.exhaust = true
        }
        val stopped = finishStop(active)
        availability.notifyStopAttempt()
        return stopped
    }

    private fun finishStop(active: Running): Boolean {
        if (stopNative(active.owner) != AndroidMirStatus.OK) return false
        running = null
        if (active.exhaust) recovery.exhaust(active.attempt) else recovery.cancel(active.attempt)
        return true
    }
}
