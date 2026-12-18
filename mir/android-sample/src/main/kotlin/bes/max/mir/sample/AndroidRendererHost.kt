/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import bes.max.mir.recovery.RendererAttempt
import bes.max.mir.recovery.RendererRecovery
import bes.max.mir.recovery.RendererStop
import java.io.File
import java.io.IOException

/** Shared by both samples on the main thread for the lifetime of this process. */
internal class AndroidRendererHost private constructor(
    val path: String,
    val recovery: RendererRecovery?,
) {
    private enum class StopReason { StartupRollback, SurfaceLoss, RendererFailure }
    private class PendingStop(val owner: Long, val attempt: RendererAttempt, val reason: StopReason)
    private var pendingStop: PendingStop? = null

    val canLaunchProbe get() = recovery != null && !recovery.effectiveSafe && recovery.active == null

    fun retainRollback(owner: Long, attempt: RendererAttempt) {
        retain(owner, attempt, StopReason.StartupRollback)
    }

    fun retainRuntimeStop(owner: Long, attempt: RendererAttempt, failed: Boolean) {
        retain(owner, attempt, if (failed) StopReason.RendererFailure else StopReason.SurfaceLoss)
    }

    private fun retain(owner: Long, attempt: RendererAttempt, reason: StopReason) {
        val policy = checkNotNull(recovery)
        check(pendingStop == null && owner != 0L)
        check(policy.active === attempt || !policy.storageReady)
        pendingStop = PendingStop(owner, attempt, reason)
    }

    fun retryRollback(stop: (Long) -> Int): RendererStop? {
        val pending = pendingStop ?: return null
        if (pending.reason != StopReason.StartupRollback) return RendererStop.Busy
        return retry(pending, stop)
    }

    fun retryRuntimeStop(): RendererStop? {
        val pending = pendingStop ?: return null
        if (pending.reason == StopReason.StartupRollback) return null
        return retry(pending) { BackendNative.stop(it) }
    }

    private fun retry(pending: PendingStop, stop: (Long) -> Int): RendererStop? {
        if (stop(pending.owner) != 0) return RendererStop.Busy
        pendingStop = null
        val policy = checkNotNull(recovery)
        if (!policy.storageReady) return RendererStop.StorageFailure
        if (pending.reason == StopReason.RendererFailure) return policy.exhaust(pending.attempt)
        if (policy.cancel(pending.attempt)) return null
        return if (policy.storageReady) RendererStop.Stale else RendererStop.StorageFailure
    }

    fun allowBgfx(command: String?, fresh: Boolean): Boolean {
        val policy = recovery ?: return false
        if (!policy.storageReady) return false
        if (fresh) {
            when (command) {
                "safe" -> policy.setManualSafe(true)
                "reset" -> policy.setManualSafe(false)
            }
        }
        return policy.storageReady && !policy.manualSafe
    }

    companion object {
        fun open(directory: File, create: (String?) -> RendererRecovery): AndroidRendererHost {
            val file = File(directory, "mir-bgfx-fatal")
            val policy = try {
                consume(file, create)
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
            return AndroidRendererHost(file.absolutePath, policy)
        }

        private fun consume(file: File, create: (String?) -> RendererRecovery): RendererRecovery? {
            if (!file.exists()) return create(null)
            if (!file.isFile) return null
            val token = file.inputStream().buffered().use { input ->
                val value = StringBuilder()
                var byte = input.read()
                while (byte != -1) {
                    if (byte !in 33..126 || value.length == 128) return@use null
                    value.append(byte.toChar())
                    byte = input.read()
                }
                value.toString()
            }
            val policy = create(token)
            if (!policy.storageReady || !file.delete()) return null
            return policy
        }
    }
}
