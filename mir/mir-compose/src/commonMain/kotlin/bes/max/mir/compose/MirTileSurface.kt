/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import bes.max.mir.*
import bes.max.mir.graphics.*
import bes.max.mir.tiles.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Conservative limits for one mobile raster or vector tile surface. */
fun surfaceTileLimits(): TileLimits = TileLimits(
    maxReads = 4, maxPainters = 1, maxQueued = 64, maxPlanWork = 100000,
    maxDraws = 10000, maxImages = 64, maxUploadBytes = 8L shl 20,
    maxVisibleBytes = 32L shl 20, maxEncodedBytes = 16L shl 20,
    maxDecodedBytes = 32L shl 20, maxWorkingBytes = 128L shl 20,
)

internal fun TileLimits.forSurface() = copy(maxUploadBytes = minOf(maxUploadBytes, 8L shl 20))

/**
 * Display retained tile sources on one mobile bgfx surface. Supply bounded [modifier] dimensions.
 * The native view sets the physical viewport around [camera]. Changing [limits] or [budget]
 * restarts admission. Keep readers alive until all their callbacks return.
 * [onSubmitted] receives a viewport after submission, without a display timing guarantee.
 * [onFailure] reports invalid input, persistent contention or driver loss. Change the Compose
 * key to retry. JVM and renderer-free builds report [MirError.DriverFailure].
 */
@Composable
fun MirTileSurface(
    camera: Camera,
    modifier: Modifier,
    onFailure: (MirError) -> Unit,
    limits: TileLimits = surfaceTileLimits(),
    budget: TileWorkBudget? = null,
    onSubmitted: (SceneViewport) -> Unit = {},
    layers: MirTileLayers.() -> Unit,
) {
    val latestCamera by rememberUpdatedState(camera)
    val latestLayers by rememberUpdatedState(layers)
    val accepted by rememberUpdatedState(onSubmitted)
    val failed by rememberUpdatedState(onFailure)
    var target by remember { mutableStateOf<SurfaceTarget?>(null) }
    val gate = remember { Mutex() }
    NativeTileWindow(modifier, remember {
        { next ->
            target?.let { old ->
                old.valid = false
                mobileLease.finish(old) { failed(it) }
            }
            target = next
        }
    })
    val window = target ?: return
    LaunchedEffect(window, limits, budget) {
        gate.withLock {
            window.runWindow({ failed(it) }) { report ->
                withRenderer(limits.forSurface(), budget, report) { renderer ->
                    var attempts = 0
                    var issue = mobileLease.acquireWindow(window)
                    while (issue == MirError.Busy && window.valid && attempts++ < 60) {
                        delay(32)
                        if (window.valid) issue = mobileLease.acquireWindow(window)
                    }
                    if (!window.valid) return@withRenderer
                    if (issue != null) {
                        report(issue)
                        return@withRenderer
                    }
                    mobileLease.present(window, report) {
                        var rejected: MirError? = null
                        val cache = TextureSlotCache()
                        driveRenderer(renderer, 1L, { SceneViewport(latestCamera, window.width, window.height) },
                            { latestLayers }, { frame ->
                                if (!window.valid) return@driveRenderer TileSubmission.Dropped
                                val staged = cache.stageTiles(frame.graphics)
                                if (cache.render(staged, window.device::upload) {
                                        window.device.submit(staged, it, cache.atlasSlots)
                                    }) {
                                    if (cache.canAdvance(frame.graphics, staged)) renderer.requestFrame()
                                    TileSubmission.Submitted
                                } else TileSubmission.ContextLost
                            }, { accepted(it) }, { rejected = it }, suspendOnExit = false)
                        rejected
                    }
                }
            }
        }
    }
}

internal suspend fun SurfaceTarget.runWindow(
    failed: (MirError) -> Unit,
    run: suspend ((MirError) -> Unit) -> Unit,
) {
    if (!valid) return
    val owner = currentCoroutineContext()
    run { error ->
        if (valid && (owner.isActive || error == MirError.DriverFailure)) failed(error)
    }
}

@Composable
internal expect fun NativeTileWindow(modifier: Modifier, change: (SurfaceTarget?) -> Unit)

internal interface SurfaceDevice {
    fun start(): MirError?
    fun stop(): Boolean
    fun upload(slot: Int, image: TextureImage): Boolean
    fun submit(frame: GraphicsFrame, slots: IntArray, atlas: Long): Boolean
}

internal class SurfaceTarget(val width: Int, val height: Int, val device: SurfaceDevice) {
    var valid = true
}

private val mobileLease = SurfaceLease()

internal class SurfaceLease {
    private var active: SurfaceTarget? = null
    private var stopping = false

    fun acquire(target: SurfaceTarget): MirError? {
        if (!target.valid) return MirError.Detached
        active?.let { if (!stopping || !release(it)) return MirError.Busy }
        val error = target.device.start()
        if (error == null) active = target
        return error
    }

    fun acquireWindow(target: SurfaceTarget): MirError? {
        val issue = acquire(target)
        return if (issue == MirError.Busy && stopping) MirError.DriverFailure else issue
    }

    fun finish(target: SurfaceTarget, failure: (MirError) -> Unit) {
        if (active === target && !stopping && !release(target)) failure(MirError.DriverFailure)
    }

    inline fun present(target: SurfaceTarget, noinline failure: (MirError) -> Unit, draw: () -> MirError?) {
        var rejected: MirError? = null
        try {
            rejected = draw()
        } finally {
            finish(target, failure)
            if (target.valid && !stopping) rejected?.let(failure)
        }
    }

    fun release(target: SurfaceTarget): Boolean {
        if (active !== target) return true
        stopping = true
        if (!target.device.stop()) return false
        active = null
        stopping = false
        return true
    }
}
