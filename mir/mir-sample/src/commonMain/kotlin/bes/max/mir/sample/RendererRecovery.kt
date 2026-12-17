/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

enum class RendererPlatform { Android29, Android30Plus, Ios }
enum class RendererImplementation { Bgfx, Direct }
enum class RendererBackend { Vulkan, Gles, Metal }
enum class RendererEvidence { Fatal, NativeExit }

data class RendererLaunch(val id: String, val pid: Int, val processName: String, val startedAtMillis: Long)

data class RendererExit(
    val pid: Int,
    val processName: String,
    val timestampMillis: Long,
    val token: String?,
    val nativeCrash: Boolean,
)

data class RendererCrash(val backend: RendererBackend, val presented: Boolean, val evidence: RendererEvidence)

/**
 * The iOS bridge supplies synchronous, atomic storage and an empty exit list.
 * Return null for absent state, an empty string on read failure and false on write failure.
 * [publishAttempt] is best effort on Android 30+ and a no-op on other platforms.
 */
interface RendererStore {
    fun read(): String?
    fun write(state: String): Boolean
    fun publishAttempt(token: String)
}

sealed interface RendererDecision

class RendererAttempt internal constructor(
    val backend: RendererBackend,
    val token: String,
    val implementation: RendererImplementation,
) : RendererDecision

enum class RendererStop : RendererDecision { Safe, Busy, RestartRequired, Unsupported, Stale, Exhausted, StorageFailure }

/**
 * Create once per process before graphics startup and serialize calls on the coordinator thread.
 * Supply a new UUID per launch. Native code writes the ASCII attempt token to a separate file
 * on fatal callbacks. Acknowledge that file only after [storageReady] confirms durable consumption.
 * Evidence applies to the whole process and cannot identify the responsible surface.
 * Missing breadcrumbs and unreported native crashes cannot be inferred from a marker alone.
 */
class RendererRecovery(
    private val store: RendererStore,
    private val platform: RendererPlatform,
    private val launch: RendererLaunch,
    fatalToken: String?,
    exits: List<RendererExit>,
    private val directAvailable: Boolean = false,
) {
    private var state = RendererRecoveryState()
    private var sequence = 0L
    private var selectedImplementation: RendererImplementation? = null
    private var selectedBackend: RendererBackend? = null
    private var reconstructed = false
    private var allowFallback = false
    private var exhausted = false

    var storageReady = false
        private set
    var active: RendererAttempt? = null
        private set
    val crash: RendererCrash?
    val manualSafe get() = state.manualSafe
    val effectiveSafe get() = !storageReady || manualSafe || state.safe || exhausted
    val crashCount get() = listOf(state.vulkanFailed, state.safe).count { it }

    init {
        val raw = store.read()
        val previous = if (raw == null) RendererRecoveryState() else RendererRecoveryState.decode(raw)
        if (previous != null && launch.valid() && previous.marker?.launch?.id != launch.id) {
            state = previous
            storageReady = true
            val evidence = previous.marker?.attribute(platform, launch.startedAtMillis, fatalToken, exits)
            crash = if (previous.marker != null && save(previous.consume(evidence))) evidence else null
        } else {
            crash = null
        }
    }

    fun setManualSafe(enabled: Boolean): Boolean = save(state.copy(manualSafe = enabled))

    fun begin(
        forced: RendererBackend? = null,
        implementation: RendererImplementation? = null,
    ): RendererDecision {
        if (!storageReady) return RendererStop.StorageFailure
        if (exhausted) return RendererStop.Exhausted
        if (manualSafe || state.safe) return RendererStop.Safe
        val ios = platform == RendererPlatform.Ios
        if (forced != null && (forced == RendererBackend.Metal) != ios) return RendererStop.Unsupported
        if (forced == RendererBackend.Vulkan && state.vulkanFailed) return RendererStop.Safe
        val driver = implementation ?: selectedImplementation ?: RendererImplementation.Bgfx
        if (selectedImplementation != null && driver != selectedImplementation) return RendererStop.RestartRequired
        if (forced != null && selectedBackend != null && forced != selectedBackend) return RendererStop.RestartRequired
        if (selectedBackend == RendererBackend.Vulkan && forced != null && allowFallback) {
            return RendererStop.RestartRequired
        }
        if (active != null) return RendererStop.Busy
        if (driver == RendererImplementation.Direct && !directAvailable) return RendererStop.Unsupported
        if (selectedBackend == null) allowFallback = forced == null
        val backend = selectedBackend ?: forced ?: when {
            ios -> RendererBackend.Metal
            state.vulkanFailed -> RendererBackend.Gles
            else -> RendererBackend.Vulkan
        }
        return arm(backend, driver)
    }

    /** After coordinated teardown, retire every surface epoch before replacing the device. */
    fun reconstruct(attempt: RendererAttempt): RendererDecision {
        if (attempt !== active) return RendererStop.Stale
        if (attempt.implementation != RendererImplementation.Direct) return RendererStop.Unsupported
        if (manualSafe) return exhaust(attempt)
        if (reconstructed) return fallbackOrStop(attempt)
        reconstructed = true
        active = null
        return arm(attempt.backend, attempt.implementation)
    }

    /** Call after releasing the failed initialization. Device loss after presentation is not retried. */
    fun recover(attempt: RendererAttempt): RendererDecision {
        if (attempt !== active || state.marker?.presented != false) return RendererStop.Stale
        return fallbackOrStop(attempt)
    }

    private fun fallbackOrStop(attempt: RendererAttempt): RendererDecision {
        if (allowFallback && attempt.backend == RendererBackend.Vulkan && !manualSafe) {
            active = null
            return arm(RendererBackend.Gles, attempt.implementation)
        }
        return exhaust(attempt)
    }

    /** After teardown, a presented primary cannot enter initialization fallback. */
    fun recoverSecondary(attempt: RendererAttempt): RendererDecision =
        if (state.marker?.presented == true) exhaust(attempt) else recover(attempt)

    fun exhaust(attempt: RendererAttempt): RendererStop {
        if (attempt !== active) return RendererStop.Stale
        exhausted = true
        return if (cancel(attempt)) RendererStop.Exhausted else RendererStop.StorageFailure
    }

    /** Only after the last owner shuts down cleanly. Surface loss keeps the process attempt alive. */
    fun cancel(attempt: RendererAttempt): Boolean {
        if (active !== attempt) return false
        active = null
        return save(state.copy(marker = null))
    }

    internal fun presented(): Boolean {
        val marker = state.marker ?: return false
        return marker.presented || save(state.copy(marker = marker.copy(presented = true)))
    }

    private fun arm(backend: RendererBackend, implementation: RendererImplementation): RendererDecision {
        val marker = RendererMarker(launch, backend, ++sequence)
        if (!save(state.copy(marker = marker))) return RendererStop.StorageFailure
        if (platform == RendererPlatform.Android30Plus) store.publishAttempt(marker.token)
        selectedImplementation = implementation
        selectedBackend = backend
        return RendererAttempt(backend, marker.token, implementation).also { active = it }
    }

    private fun save(next: RendererRecoveryState): Boolean {
        if (!storageReady) return false
        if (!store.write(next.encode())) {
            storageReady = false
            active = null
            return false
        }
        state = next
        return true
    }
}

class RendererSurface(private val owner: RendererRecovery) {
    private var current: RendererWork? = null

    fun attach(): RendererWork {
        val attempt = checkNotNull(owner.active)
        return RendererWork(this, attempt).also { current = it }
    }

    fun detach() {
        current = null
    }

    internal fun accepts(work: RendererWork) = current === work && owner.active === work.attempt

    internal fun presented(work: RendererWork) = accepts(work) && owner.presented()
}

/** Capture at enqueue time and check again on the coordinator immediately before submission. */
class RendererWork internal constructor(private val surface: RendererSurface, val attempt: RendererAttempt) {
    fun isCurrent() = surface.accepts(this)
    fun presented() = surface.presented(this)
}
