/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.recovery

/** Platform capabilities used for backend choice and crash attribution. */
enum class RendererPlatform {
    /** Android API 29 supports native fatal tokens only. */
    Android29,
    /** Android API 30 or later also supports native process exit records. */
    Android30Plus,
    /** Apple mobile hosts use Metal and native fatal tokens. */
    Ios,
}

/** Implementation pinned by the first durably armed attempt in the process. */
enum class RendererImplementation {
    /** The default bgfx implementation. */
    Bgfx,
    /** The optional direct graphics implementation, when supplied by the host. */
    Direct,
}

/** Graphics API for one attempt. Names are part of the persisted journal and native token. */
enum class RendererBackend {
    /** Preferred automatic Android backend until a Vulkan crash is confirmed. */
    Vulkan,
    /** Android OpenGL ES backend, also used for automatic Vulkan fallback. */
    Gles,
    /** Metal backend for iOS. */
    Metal,
}

/** Evidence matching a previously journaled attempt. An abandoned marker alone is insufficient. */
enum class RendererEvidence {
    /** The fatal callback recorded the exact attempt token. */
    Fatal,
    /** One Android native crash record matched the process, time interval and token. */
    NativeExit,
}

/** Process identity for a single launch. Invalid fields cause recovery to fail closed. */
data class RendererLaunch(
    /** Fresh launch ID, 1–64 ASCII letters, digits or hyphens. A UUID is suitable. */
    val id: String,
    /** Positive operating system process ID. */
    val pid: Int,
    /** Exact process name, 1–255 characters without carriage returns or line feeds. */
    val processName: String,
    /** Positive process start time in milliseconds since the Unix epoch. */
    val startedAtMillis: Long,
)

/** Historical Android process exit. Only API 30 and later can supply this evidence. */
data class RendererExit(
    /** Operating system ID of the exited process. */
    val pid: Int,
    /** Exact name of the exited process. */
    val processName: String,
    /** Exit time in Unix epoch milliseconds, compared against consecutive launch times. */
    val timestampMillis: Long,
    /** Attempt token from the process state summary, or null when unavailable. */
    val token: String?,
    /** True only when the operating system reports a native crash. */
    val nativeCrash: Boolean,
)

/** Process-wide attribution for the preceding attempt. It cannot identify a particular surface. */
data class RendererCrash(
    /** Graphics API recorded before startup. */
    val backend: RendererBackend,
    /** Whether a confirmed presentation had been persisted before failure. */
    val presented: Boolean,
    /** Source of the matching token. A fatal callback takes precedence over exit history. */
    val evidence: RendererEvidence,
)

/**
 * Host-owned synchronous journal accessed on the recovery coordinator thread.
 * Report storage errors through the documented return values. Exceptions propagate.
 */
interface RendererStore {
    /** Returns the complete opaque journal, null if absent, or an empty string on read failure. */
    fun read(): String?

    /** Atomically replaces the journal with [state]. Return true only after durable success. */
    fun write(state: String): Boolean

    /** Best-effort publication of [token] to the Android API 30+ process state summary after a successful write. */
    fun publishAttempt(token: String)
}

/** A durable [RendererAttempt] authorizes startup. A [RendererStop] prohibits that start. */
sealed interface RendererDecision

/** Identity-bound authorization for one graphics initialization. Keep the same object for lifecycle callbacks. */
class RendererAttempt internal constructor(
    /** Graphics API the host must initialize. */
    val backend: RendererBackend,
    /** ASCII token to pass to the native fatal recorder unchanged. */
    val token: String,
    /** Graphics implementation to use for this attempt. */
    val implementation: RendererImplementation,
) : RendererDecision

/** Reason no new graphics attempt was authorized. */
enum class RendererStop : RendererDecision {
    /** Manual safe mode or a recorded failure prevents this start. */
    Safe,
    /** A process attempt is still active. Wait for its owner to finish. */
    Busy,
    /** The request conflicts with the process backend, implementation or fallback policy. */
    RestartRequired,
    /** The requested platform, implementation or operation is unavailable. */
    Unsupported,
    /** The attempt has retired or is no longer eligible for the requested transition. */
    Stale,
    /** The process has exhausted recovery. Further starts require a new launch. */
    Exhausted,
    /** The launch or journal was invalid, or the host could not read or persist state. */
    StorageFailure,
}

/**
 * Coordinates one process's graphics startup and recovery. Construct once before graphics
 * initialization and serialize all policy, surface and work calls on the host coordinator thread.
 * All operations are synchronous. The host owns native teardown and must complete it before
 * retiring an attempt. A surface detach alone does not end a process attempt.
 *
 * @param store Host journal retained for the process lifetime.
 * @param platform Backend and crash evidence capabilities of this host.
 * @param launch Fresh process identity. Reusing the previous marker's launch ID fails closed.
 * @param fatalToken Previous native fatal token, or null if absent. Acknowledge the native file
 * only after [storageReady] confirms that any prior marker was durably consumed.
 * @param exits Historical Android process exits inspected during construction. Pass an empty list
 * on iOS, Android API 29 or when exit history is unavailable.
 * @param directAvailable Whether the host includes a direct implementation. Defaults to false.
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

    /** True while the launch and journal are valid and all required writes have succeeded. */
    var storageReady = false
        private set
    /** Currently armed attempt, or null after retirement, before startup or after a storage failure. */
    var active: RendererAttempt? = null
        private set
    /** Confirmed and durably consumed crash from the previous launch, or null if none was established. */
    val crash: RendererCrash?
    /** Persisted user choice to disable graphics startup, independent of confirmed failures. */
    val manualSafe get() = state.manualSafe
    /** True when invalid storage, a safe-mode choice, a latched failure or exhaustion blocks automatic startup. */
    val effectiveSafe get() = !storageReady || manualSafe || state.safe || exhausted
    /** Number of latched failure categories (Vulkan and safe mode), from zero to two. Repeats do not accumulate. */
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

    /** Persists [enabled] without clearing crash history. Returns false on storage failure.
Changing the preference does not tear down an active device. */
    fun setManualSafe(enabled: Boolean): Boolean = save(state.copy(manualSafe = enabled))

    /**
     * Arms an attempt before native startup, or returns a [RendererStop] without granting ownership.
     * [forced] defaults to automatic backend selection. An explicitly forced first attempt disables
     * automatic fallback. [implementation] defaults to the process choice, initially bgfx.
     * The first successful start authorization pins these choices across clean stops.
     */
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

    /**
     * After coordinated teardown, rearm the active Direct [attempt] once per process, including
     * after presentation. On a subsequent loss try eligible GLES fallback or stop. Retire all
     * surface work before replacing the device. Stale and unsupported calls leave ownership intact.
     */
    fun reconstruct(attempt: RendererAttempt): RendererDecision {
        if (attempt !== active) return RendererStop.Stale
        if (attempt.implementation != RendererImplementation.Direct) return RendererStop.Unsupported
        if (manualSafe) return exhaust(attempt)
        if (reconstructed) return fallbackOrStop(attempt)
        reconstructed = true
        active = null
        return arm(attempt.backend, attempt.implementation)
    }

    /**
     * After releasing a failed initialization, try GLES for an automatic Vulkan [attempt] or
     * exhaust recovery. Returns [RendererStop.Stale] for retired or already presented attempts.
     */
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

    /**
     * After teardown following a secondary surface failure, exhaust a presented [attempt].
     * Before presentation, apply the same fallback policy as [recover].
     */
    fun recoverSecondary(attempt: RendererAttempt): RendererDecision =
        if (state.marker?.presented == true) exhaust(attempt) else recover(attempt)

    /**
     * Disables future starts in this process and clears the active [attempt] after teardown.
     * Returns [RendererStop.Stale] for a retired attempt or [RendererStop.StorageFailure] if clearing failed.
     */
    fun exhaust(attempt: RendererAttempt): RendererStop {
        if (attempt !== active) return RendererStop.Stale
        exhausted = true
        return if (cancel(attempt)) RendererStop.Exhausted else RendererStop.StorageFailure
    }

    /**
     * Retires [attempt] after the last owner shuts down cleanly. Returns false for a stale attempt
     * or a failed journal write. A successful cancellation permits restart with the pinned choices.
     */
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

/**
 * Tracks one surface attachment at a time for the process policy [owner].
 * Use one instance per surface and serialize operations on the policy coordinator thread.
 */
class RendererSurface(private val owner: RendererRecovery) {
    private var current: RendererWork? = null

    /**
     * Starts a new attachment and invalidates earlier work for this surface. Returns the token
     * to capture when queuing work. Throws [IllegalStateException] if no attempt is active.
     */
    fun attach(): RendererWork {
        val attempt = checkNotNull(owner.active)
        return RendererWork(this, attempt).also { current = it }
    }

    /** Invalidates queued work for this surface without cancelling the shared process attempt. */
    fun detach() {
        current = null
    }

    internal fun accepts(work: RendererWork) = current === work && owner.active === work.attempt

    internal fun presented(work: RendererWork) = accepts(work) && owner.presented()
}

/** Captures the surface attachment and process attempt that own queued work. */
class RendererWork internal constructor(
    private val surface: RendererSurface,
    /** Attempt that was active when the surface attached. */
    val attempt: RendererAttempt,
) {
    /** Check on the coordinator immediately before submission. False after detach, reattach or attempt retirement. */
    fun isCurrent() = surface.accepts(this)

    /**
     * Records confirmed presentation, never mere frame submission. Repeated confirmations are
     * idempotent. Returns false if work is stale or the journal update failed.
     */
    fun presented() = surface.presented(this)
}
