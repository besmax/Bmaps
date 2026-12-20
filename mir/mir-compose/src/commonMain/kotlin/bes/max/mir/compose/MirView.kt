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
 * Retain sources across recompositions. Use a new generation for every new surface.
 */
@Composable
fun MirView(
    renderer: MirRenderer,
    viewport: SceneViewport,
    surfaceGeneration: Long,
    present: (TileFrame) -> TileSubmission,
    layers: MirTileLayers.() -> Unit,
) {
    val latestView by rememberUpdatedState(viewport)
    val latestLayers by rememberUpdatedState(layers)
    val submit by rememberUpdatedState(present)
    val gate = remember(renderer) { Mutex() }
    LaunchedEffect(renderer, surfaceGeneration) {
        gate.withLock {
            val updates = Mutex()
            try {
                coroutineScope {
                    launch {
                        snapshotFlow { MirTileLayers.snapshot(latestLayers) to latestView }.collect { (content, view) ->
                            updates.withLock {
                                renderer.layers(content).requireAccepted()
                                renderer.update(view, surfaceGeneration).requireAccepted()
                            }
                        }
                    }
                    while (isActive) {
                        if (renderer.awaitFrame() != surfaceGeneration) continue
                        val time = withFrameNanos { it }
                        updates.withLock { renderer.draw(time, submit).requireAccepted() }
                    }
                }
            } finally {
                withContext(NonCancellable) { renderer.suspendSurface(surfaceGeneration) }
            }
        }
    }
}

/** Own a renderer for this composition. Keep the synchronous presenter and native surface in the host. */
@Composable
fun MirView(
    limits: TileLimits,
    viewport: SceneViewport,
    surfaceGeneration: Long,
    present: (TileFrame) -> TileSubmission,
    layers: MirTileLayers.() -> Unit,
) {
    val owner = rememberCoroutineScope()
    val renderer = remember(owner, limits) {
        when (val result = openMirRenderer(owner, limits)) {
            is MirResult.Ok -> result.value
            is MirResult.Err -> error(result.reason)
        }
    }
    LaunchedEffect(renderer) {
        try {
            awaitCancellation()
        } finally {
            withContext(NonCancellable) { renderer.close() }
        }
    }
    MirView(renderer, viewport, surfaceGeneration, present, layers)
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
    MirView(renderer, mercatorViewport(longitude, latitude, zoom, width, height), surfaceGeneration, present, layers)
}

private fun MirResult<Unit>.requireAccepted() {
    if (this is MirResult.Err) error(reason)
}
