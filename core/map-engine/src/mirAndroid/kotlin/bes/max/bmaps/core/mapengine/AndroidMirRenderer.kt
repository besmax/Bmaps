/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.mir.sample.RendererAttempt
import bes.max.mir.sample.RendererRecovery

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
    private val stopNative: (Long) -> Int,
) {
    private class Running(val owner: Long, val attempt: RendererAttempt) {
        var stopping = false
        var exhaust = false
    }

    private var running: Running? = null

    fun start(startNative: (RendererAttempt, LongArray) -> Int): Long {
        running?.let { if (!it.stopping || !finishStop(it)) return 0L }

        var decision = recovery.begin()
        while (decision is RendererAttempt) {
            val output = LongArray(1)
            when (startNative(decision, output)) {
                AndroidMirStatus.OK -> {
                    val owner = output[0]
                    if (owner == 0L) break
                    running = Running(owner, decision)
                    return owner
                }
                AndroidMirStatus.INIT, AndroidMirStatus.RESOURCES -> {
                    decision = recovery.recover(decision)
                }
                AndroidMirStatus.BUSY -> {
                    recovery.cancel(decision)
                    return 0L
                }
                else -> break
            }
        }
        if (decision is RendererAttempt) recovery.exhaust(decision)
        return 0L
    }

    fun stop(owner: Long, failure: Int = AndroidMirStatus.OK): Boolean {
        val active = running?.takeIf { it.owner == owner } ?: return false
        active.stopping = true
        when (failure) {
            AndroidMirStatus.LIMIT, AndroidMirStatus.INIT, AndroidMirStatus.RESOURCES,
            AndroidMirStatus.UNSUPPORTED, AndroidMirStatus.IO -> active.exhaust = true
        }
        return finishStop(active)
    }

    private fun finishStop(active: Running): Boolean {
        if (stopNative(active.owner) != AndroidMirStatus.OK) return false
        running = null
        if (active.exhaust) recovery.exhaust(active.attempt) else recovery.cancel(active.attempt)
        return true
    }
}
