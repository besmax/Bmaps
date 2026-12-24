/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.runtime.*
import bes.max.mir.*
import bes.max.mir.tiles.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.*

/** Normalized Web Mercator world. Zoom zero spans 256 physical pixels without world repetition. */
fun mercatorViewport(
    longitude: Double, latitude: Double, zoom: Double, width: Int, height: Int, clockwiseDegrees: Double = 0.0,
): SceneViewport {
    require(longitude in -180.0..180.0 && latitude in -90.0..90.0)
    val radians = latitude.coerceIn(-85.0511287798066, 85.0511287798066) * PI / 180
    val centerY = ((1 - asinh(tan(radians)) / PI) * .5).coerceIn(0.0, 1.0)
    return SceneViewport(Camera((longitude + 180) / 360, centerY, 256 * 2.0.pow(zoom), clockwiseDegrees), width, height)
}

/**
 * Drive a caller-owned renderer and synchronous surface presenter from the Compose frame clock.
 * Mount beside the host surface. Disposal suspends its generation without closing the renderer.
 * Rejected operations end presentation. Use the overload with onFailure for diagnostics.
 * Retain sources across recompositions. Use a new generation for every new surface.
 */
@Composable
fun MirView(
    renderer: MirRenderer,
    viewport: SceneViewport,
    surfaceGeneration: Long,
    present: (TileFrame) -> TileSubmission,
    layers: MirTileLayers.() -> Unit,
) = MirView(renderer, viewport, surfaceGeneration, present, {}, layers)

/** Report rejected operations to [onFailure] and stop presenting the failed generation. */
@Composable
fun MirView(
    renderer: MirRenderer,
    viewport: SceneViewport,
    surfaceGeneration: Long,
    present: (TileFrame) -> TileSubmission,
    onFailure: (MirError) -> Unit,
    layers: MirTileLayers.() -> Unit,
) {
    val failure by rememberUpdatedState(onFailure)
    val latestView by rememberUpdatedState(viewport)
    val latestLayers by rememberUpdatedState(layers)
    val submit by rememberUpdatedState(present)
    val gate = remember(renderer) { Mutex() }
    LaunchedEffect(renderer, surfaceGeneration) {
        gate.withLock {
            driveRenderer(renderer, surfaceGeneration, { latestView }, { latestLayers }, { submit(it) }, {}, { failure(it) })
        }
    }
}

internal suspend fun driveRenderer(
    renderer: MirRenderer,
    generation: Long,
    viewport: () -> SceneViewport,
    layers: () -> MirTileLayers.() -> Unit,
    present: (TileFrame) -> TileSubmission,
    submitted: (SceneViewport) -> Unit,
    failure: (MirError) -> Unit,
    suspendOnExit: Boolean = true,
) {
    var rejected: MirError? = null
    val updates = Mutex()
    try {
        coroutineScope {
            val changes = launch {
                snapshotFlow { MirTileLayers.snapshot(layers()) to viewport() }.collect { (content, view) ->
                    updates.withLock {
                        renderer.layers(content).requireAccepted()
                        renderer.update(view, generation).requireAccepted()
                    }
                }
            }
            try {
                while (isActive) {
                    if (renderer.awaitFrame() != generation) continue
                    val time = withFrameNanos { it }
                    var result = TileSubmission.Dropped
                    var accepted: SceneViewport? = null
                    updates.withLock {
                        renderer.draw(time) {
                            accepted = it.viewport
                            result = present(it)
                            result
                        }.requireAccepted()
                    }
                    if (result == TileSubmission.ContextLost) throw Rejected(MirError.DriverFailure)
                    if (result == TileSubmission.Submitted) accepted?.let(submitted)
                }
            } finally {
                changes.cancel()
            }
        }
    } catch (rejection: Rejected) {
        rejected = rejection.reason
    } catch (_: kotlinx.coroutines.channels.ClosedReceiveChannelException) {
        if (currentCoroutineContext().isActive) rejected = MirError.Closed
    } finally {
        if (suspendOnExit) withContext(NonCancellable) { renderer.suspendSurface(generation) }
    }
    currentCoroutineContext().ensureActive()
    rejected?.let(failure)
}

// A managed window must stop before close cancels its readers, even on effect cancellation.
internal suspend fun withStreamOwner(block: suspend (CoroutineScope) -> Unit) {
    val lifetime = Job()
    try {
        block(CoroutineScope(currentCoroutineContext() + lifetime))
    } finally {
        withContext(NonCancellable) { lifetime.cancelAndJoin() }
    }
}

internal suspend fun withRenderer(
    limits: TileLimits,
    budget: TileWorkBudget?,
    failure: (MirError) -> Unit,
    use: suspend (MirRenderer) -> Unit,
) = withStreamOwner { owner ->
    when (val result = openMirRenderer(owner, limits, budget)) {
        is MirResult.Err -> failure(result.reason)
        is MirResult.Ok -> try {
            use(result.value)
        } finally {
            withContext(NonCancellable) { result.value.close() }
        }
    }
}

/** Own a renderer for this composition. Use the overload with onFailure to observe rejection. */
@Composable
fun MirView(
    limits: TileLimits,
    viewport: SceneViewport,
    surfaceGeneration: Long,
    present: (TileFrame) -> TileSubmission,
    layers: MirTileLayers.() -> Unit,
) = MirView(limits, viewport, surfaceGeneration, present, {}, layers)

/** Report rejected operations to [onFailure] and stop presenting the failed generation. */
@Composable
fun MirView(
    limits: TileLimits,
    viewport: SceneViewport,
    surfaceGeneration: Long,
    present: (TileFrame) -> TileSubmission,
    onFailure: (MirError) -> Unit,
    layers: MirTileLayers.() -> Unit,
) {
    val failure by rememberUpdatedState(onFailure)
    val latestView by rememberUpdatedState(viewport)
    val latestLayers by rememberUpdatedState(layers)
    val submit by rememberUpdatedState(present)
    val gate = remember { Mutex() }
    val generation by rememberUpdatedState(surfaceGeneration)
    LaunchedEffect(limits) {
        gate.withLock {
            withRenderer(limits, null, { failure(it) }) { renderer ->
                snapshotFlow { generation }.collectLatest { token ->
                    driveRenderer(renderer, token, { latestView }, { latestLayers }, { submit(it) }, {}, { failure(it) })
                }
            }
        }
    }
}

/** Drive normalized XYZ layers on a caller-owned surface at the supplied geographic pose. */
@Composable
fun MirMap(
    renderer: MirRenderer,
    longitude: Double,
    latitude: Double,
    zoom: Double,
    width: Int,
    height: Int,
    surfaceGeneration: Long,
    present: (TileFrame) -> TileSubmission,
    layers: MirTileLayers.() -> Unit,
) {
    MirMap(renderer, longitude, latitude, zoom, width, height, surfaceGeneration, present, {}, layers)
}

/** Drive a geographic viewport and report failed renderer operations through [onFailure]. */
@Composable
fun MirMap(
    renderer: MirRenderer,
    longitude: Double,
    latitude: Double,
    zoom: Double,
    width: Int,
    height: Int,
    surfaceGeneration: Long,
    present: (TileFrame) -> TileSubmission,
    onFailure: (MirError) -> Unit,
    layers: MirTileLayers.() -> Unit,
) {
    MirView(renderer, mercatorViewport(longitude, latitude, zoom, width, height),
        surfaceGeneration, present, onFailure, layers)
}

private class Rejected(val reason: MirError) : Exception()

private fun MirResult<Unit>.requireAccepted() {
    if (this is MirResult.Err) throw Rejected(reason)
}
