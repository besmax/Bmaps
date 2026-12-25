/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.camera.CameraMoveOutcome
import bes.max.bmaps.core.mapengine.camera.CameraMoveResult
import bes.max.bmaps.feature.viewer.activity.presentation.TrackLine
import bmaps.feature.viewer.generated.resources.*
import kotlin.math.pow
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.StringResource

internal class ViewerCameraMotion(
    private val scope: CoroutineScope,
    private val scene: ViewerScene,
    private val state: StateFlow<ViewerState>,
    private val channel: Channel<StringResource>,
    private val selectRegion: (Int) -> Unit,
) {
    private val renderer get() = scene.renderer
    private val generation get() = scene.generation
    private var pending: PendingLocation? = null
    private var locationRequestId = Long.MIN_VALUE
    private var vectorFocused = false
    private var activityMove: Job? = null
    private var northMove: Job? = null

    fun reset() {
        cancelLocationMove()
        vectorFocused = false
    }

    fun focusActivityPreview(lines: List<TrackLine>) {
        if (!state.value.vectorOnly || vectorFocused || renderer.camera.value == null) return
        val coordinates = lines.flatMap { line -> line.points.map { GeographicCoordinate(it.latitude, it.longitude) } }
        if (coordinates.size == 1) centerLocation(coordinates.single())
        else if (fitCoordinates(coordinates)) vectorFocused = true
    }

    fun fitCoordinates(coordinates: List<GeographicCoordinate>): Boolean {
        val camera = renderer.camera.value ?: return false
        val points = coordinates.mapNotNull(camera.pyramid::positionOf)
        if (points.isEmpty()) return false
        cancelLocationMove()
        renderer.controller.moveTo(camera.session, locationRequestId++, camera.fitRoute(points))
        return true
    }

    fun centerLocation(coordinate: GeographicCoordinate) {
        cancelLocationMove()
        if (state.value.vectorOnly) {
            if (WebMercator.normalized(coordinate) == null) return
            val scale = renderer.camera.value?.let {
                if (it.viewport.scale <= 1.0) 8192.0 else it.viewport.scale * it.fitScale * 2.0.pow(it.pyramid.levels.max)
            } ?: 8192.0
            pending = PendingLocation(coordinate, scale)
            applyPendingLocation()
            return
        }
        val layer = state.value.manifest?.layers?.firstOrNull() ?: return
        val region = WebMercator.splitBounds(layer.bounds).orEmpty().indexOfFirst { bounds ->
            coordinate.latitude in bounds.south..bounds.north && coordinate.longitude in bounds.west..bounds.east
        }
        if (region < 0) {
            channel.trySend(Res.string.location_outside_map)
            return
        }
        val scale = renderer.camera.value?.let {
            it.viewport.scale * it.fitScale * 2.0.pow(it.pyramid.levels.max)
        }
        pending = PendingLocation(coordinate, scale)
        if (region != state.value.region) selectRegion(region)
        else applyPendingLocation()
    }

    fun followActivityLocation(coordinate: GeographicCoordinate, force: Boolean = false) {
        val camera = renderer.camera.value ?: return
        val point = camera.pyramid.positionOf(coordinate) ?: return
        val target = camera.followCenter(point, force) ?: return
        activityMove?.cancel()
        val start = camera.viewport.center
        val owner = renderer
        activityMove = scope.launch {
            repeat(12) { index ->
                if (owner !== renderer || generation != camera.generation || owner.camera.value?.session != camera.session) return@launch
                val t = (index + 1) / 12.0
                val eased = t * t * (3 - 2 * t)
                val center = MapPoint(start.x + (target.x - start.x) * eased, start.y + (target.y - start.y) * eased)
                owner.controller.moveTo(camera.session, locationRequestId++, camera.viewport.copy(center = center))
                delay(25)
            }
        }
    }

    fun locationCameraResult(result: CameraMoveResult) {
        if (result.requestId < 0 && result.outcome == CameraMoveOutcome.REJECTED) {
            channel.trySend(Res.string.location_center_failed)
        }
    }

    fun cancelLocationMove() {
        northMove?.cancel()
        northMove = null
        activityMove?.cancel()
        activityMove = null
        pending = null
        if (state.value.vectorOnly) vectorFocused = true
    }

    suspend fun resetNorth(locked: Boolean) = coroutineScope {
        val owner = renderer
        val start = owner.camera.value ?: return@coroutineScope
        if (start.viewport.rotation == 0.0 || start.generation != generation) return@coroutineScope
        northMove?.cancel()
        if (!locked) northMove = coroutineContext.job
        animate(0f, 1f, animationSpec = tween(240)) { fraction, _ ->
            val current = owner.camera.value
            if (owner === renderer && generation == start.generation && current?.session == start.session && current.generation == start.generation) {
                val angle = northRotation(start.viewport.rotation, fraction.toDouble())
                owner.controller.moveTo(start.session, locationRequestId++, current.viewport.copy(rotation = angle))
            }
        }
    }

    fun applyPendingLocation() {
        val request = pending ?: return
        val camera = renderer.camera.value?.takeIf { it.generation == generation } ?: return
        val point = camera.pyramid.positionOf(request.coordinate) ?: return
        val scale = request.zoomScale?.let {
            (it / (camera.fitScale * 2.0.pow(camera.pyramid.levels.max))).coerceIn(camera.minScale, camera.maxScale)
        } ?: camera.viewport.scale
        cancelLocationMove()
        renderer.controller.moveTo(camera.session, locationRequestId++, camera.viewport.copy(center = point, scale = scale))
    }

    private class PendingLocation(val coordinate: GeographicCoordinate, val zoomScale: Double?)
}
