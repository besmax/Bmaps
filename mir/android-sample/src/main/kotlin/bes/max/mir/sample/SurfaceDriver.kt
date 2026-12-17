/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.view.Surface
import bes.max.mir.recovery.RendererAttempt
import bes.max.mir.recovery.RendererBackend
import bes.max.mir.recovery.RendererDecision
import bes.max.mir.recovery.RendererStop
import bes.max.mir.recovery.RendererSurface
import bes.max.mir.recovery.RendererWork

internal object BackendNative {
    init { System.loadLibrary("mir") }

    external fun start(
        mode: Int, inject: Boolean, surface: Surface, width: Int, height: Int, scene: LongArray?,
        path: String, token: String, result: LongArray,
    ): String
    external fun resize(owner: Long, width: Int, height: Int): Int
    external fun presented(owner: Long): Boolean
    external fun frame(owner: Long): Int
    external fun stop(owner: Long): Int
}

private object DualNative {
    init { System.loadLibrary("mir") }

    external fun add(owner: Long, surface: Surface, width: Int, height: Int): Int
    external fun remove(owner: Long): Int
    external fun resizeSecondary(owner: Long, width: Int, height: Int): Int
    external fun frame(owner: Long, first: LongArray, second: LongArray?): Int
}

internal class SurfaceDriver(
    private val host: AndroidRendererHost,
    private val useSafeRenderer: () -> Unit,
    private val report: (String) -> Unit,
) : DualDriver<Surface> {
    private val tracking = host.recovery?.let(::RendererSurface)
    private var pendingPresentation: RendererWork? = null

    private fun trackSurface() {
        tracking?.detach()
        pendingPresentation = if (running?.backend == RendererBackend.Gles) tracking?.attach() else null
    }

    private fun submitted(owner: Long, code: Int): Int {
        val work = pendingPresentation ?: return code
        if (code == 0 && work.isCurrent() && BackendNative.presented(owner)) {
            pendingPresentation = null
            if (!work.presented()) blocked(RendererStop.StorageFailure)
        }
        return code
    }

    private var storageFailureReported = false
    private var running: RendererAttempt? = null
    private var runningOwner = 0L
    private var rendererFailed = false
    private var secondaryFailed = false
    private var fallback: RendererAttempt? = null

    fun failure(stage: String, code: Int) = report("$stage failed ($code)")

    fun start(surface: Surface, width: Int, height: Int, options: BackendOptions) =
        startAttempt(surface, width, height, null, options)

    override fun start(surface: Surface, width: Int, height: Int, scene: LongArray, gles: Boolean) =
        startAttempt(surface, width, height, scene, BackendOptions(if (gles) 2 else 0, false))

    private fun startAttempt(
        surface: Surface, width: Int, height: Int, scene: LongArray?, options: BackendOptions,
    ): Long {
        val policy = host.recovery ?: return blocked(RendererStop.StorageFailure)
        host.retryRollback { BackendNative.stop(it) }?.let { return blocked(it) }
        val forced = when (options.mode) {
            1 -> RendererBackend.Vulkan
            2 -> RendererBackend.Gles
            else -> null
        }
        var decision: RendererDecision = fallback ?: policy.begin(forced)
        fallback = null
        while (decision is RendererAttempt) {
            val mode = if (decision.backend == RendererBackend.Vulkan) 1 else 2
            // JNI returns [owner, status]. A retained owner on failure means teardown failed.
            val result = LongArray(2)
            report(BackendNative.start(
                mode, options.injectFailure, surface, width, height, scene, host.path, decision.token, result,
            ))
            val owner = result[0]
            if (owner != 0L) {
                if (result[1] != 0L) {
                    host.retainRollback(owner, decision)
                    return 0L
                }
                runningOwner = owner
                running = decision
                trackSurface()
                return owner
            }
            decision = when (result[1]) {
                RECOVERABLE -> policy.recover(decision)
                TERMINAL -> policy.exhaust(decision)
                // JNI leaves the result empty when an existing owner prevents startup.
                else -> if (policy.cancel(decision)) RendererStop.Busy else RendererStop.StorageFailure
            }
        }
        return blocked(decision)
    }

    private fun blocked(reason: RendererDecision): Long {
        if (reason == RendererStop.StorageFailure) {
            if (storageFailureReported) return 0L
            storageFailureReported = true
        }
        report("selected=none reason=$reason")
        when (reason) {
            RendererStop.Safe, RendererStop.Exhausted, RendererStop.StorageFailure -> useSafeRenderer()
            else -> Unit
        }
        return 0L
    }

    private fun owns(owner: Long) = owner != 0L && owner == runningOwner

    override fun add(owner: Long, surface: Surface, width: Int, height: Int): Int {
        if (!owns(owner)) return STALE
        val code = DualNative.add(owner, surface, width, height)
        secondaryFailed = code == DualDriver.RETRY_GLES || code == SECONDARY_UNAVAILABLE
        return code
    }

    override fun remove(owner: Long) = if (owns(owner)) DualNative.remove(owner) else STALE

    override fun resize(owner: Long, secondary: Boolean, width: Int, height: Int): Int =
        render(owner) {
            if (secondary) DualNative.resizeSecondary(owner, width, height)
            else BackendNative.resize(owner, width, height).also { if (it == 0) trackSurface() }
        }

    fun resize(owner: Long, width: Int, height: Int) = resize(owner, false, width, height)

    fun frame(owner: Long) = render(owner) { submitted(owner, BackendNative.frame(owner)) }

    override fun frame(owner: Long, primary: LongArray, secondary: LongArray?) =
        render(owner) { submitted(owner, DualNative.frame(owner, primary, secondary)) }

    inline fun render(owner: Long, operation: () -> Int): Int =
        if (owns(owner)) recordResult(operation()) else staleResult()

    private fun staleResult() = STALE

    private fun recordResult(code: Int): Int {
        when (code) {
            LIMIT, INIT, RESOURCES, UNSUPPORTED, IO -> rendererFailed = true
        }
        return code
    }

    override fun stop(owner: Long): Int {
        if (!owns(owner)) return STALE
        val attempt = checkNotNull(running)
        val code = BackendNative.stop(owner)
        val failed = rendererFailed
        val secondary = secondaryFailed
        runningOwner = 0L
        tracking?.detach()
        pendingPresentation = null
        running = null
        rendererFailed = false
        secondaryFailed = false
        if (code != 0) {
            host.retainRuntimeStop(owner, attempt, failed)
            if (host.recovery?.storageReady == false) blocked(RendererStop.StorageFailure)
            return code
        }
        val policy = checkNotNull(host.recovery)
        if (failed) {
            blocked(policy.exhaust(attempt))
        } else if (secondary) {
            // DualController immediately starts the surviving primary after RETRY_GLES.
            val next = policy.recoverSecondary(attempt)
            if (next is RendererAttempt) fallback = next else blocked(next)
        } else if (!policy.cancel(attempt)) {
            blocked(RendererStop.StorageFailure)
        }
        return 0
    }

    private companion object {
        const val RECOVERABLE = 1L
        const val TERMINAL = 2L
        const val SECONDARY_UNAVAILABLE = -2

        // MIR_BGFX_* runtime statuses from mir/bgfx_coordinator.h.
        const val STALE = 4
        const val LIMIT = 5
        const val INIT = 6
        const val RESOURCES = 7
        const val UNSUPPORTED = 8
        const val IO = 9
    }
}
