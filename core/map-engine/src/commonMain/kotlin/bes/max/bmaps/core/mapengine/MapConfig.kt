/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow

/** A rectangular, tile-aligned region at the lowest source level. */
data class TilePyramid(
    val levels: ZoomRange,
    val originColumn: Long = 0,
    val originRow: Long = 0,
    val columns: Int = 1,
    val rows: Int = 1,
    val tileSize: Int = 256,
    /** Normalized footprint for a dense vector grid whose parent tiles extend beyond the saved area. */
    val contentBounds: MapWindow? = null,
) {
    init {
        contentBounds?.run {
            require(left >= 0 && top >= 0 && right <= 1 && bottom <= 1 && left < right && top < bottom)
        }
        require(levels.min in 0..63 && levels.max in levels.min..63)
        require(columns > 0 && rows > 0 && tileSize in 1..4096)
        require(TileKey(levels.min, originColumn, originRow).isValidXyz())
        val last = if (levels.min == 63) Long.MAX_VALUE else (1L shl levels.min) - 1
        require(originColumn <= last - (columns - 1) && originRow <= last - (rows - 1))
    }

    fun engineSize(): Pair<Int, Int>? {
        val shift = levels.max - levels.min
        if (shift > 30) return null
        val factor = 1L shl shift
        val width = columns.toLong() * tileSize
        val height = rows.toLong() * tileSize
        if (width > Int.MAX_VALUE / factor || height > Int.MAX_VALUE / factor) return null
        return (width * factor).toInt() to (height * factor).toInt()
    }

    fun sourceKey(localLevel: Int, row: Int, column: Int): TileKey? =
        sourceKey(localLevel, row.toLong(), column.toLong())

    fun sourceKey(localLevel: Int, row: Long, column: Long): TileKey? {
        if (localLevel !in 0..(levels.max - levels.min) || row < 0 || column < 0) return null
        // Check the parent offsets because a full level-63 axis has 2^63 tiles.
        if ((row shr localLevel) >= rows || (column shr localLevel) >= columns) return null
        return TileKey(levels.min + localLevel, (originColumn shl localLevel) + column,
            (originRow shl localLevel) + row)
    }
}

data class MapViewport(val center: MapPoint = MapPoint(0.5, 0.5), val scale: Double = 1.0, val rotation: Double = 0.0)
enum class MapCameraBounds {
    /** Preserve the existing rotation-aware viewport margins. */
    ViewportInside,
    /** Allow the center to reach every point in the pyramid, including its corners. */
    CenterInside,
}

data class MapInteractions(
    val pan: Boolean = true,
    val zoom: Boolean = true,
    val expandMirPinTargets: Boolean = false,
    val rotation: Boolean = false,
    val cameraBounds: MapCameraBounds = MapCameraBounds.ViewportInside,
    /** Applies resistance during CenterInside drags and restores the boundary on release. */
    val elasticOverscroll: Boolean = false,
)
data class MapConfig(
    val pyramid: TilePyramid,
    val initialViewport: MapViewport = MapViewport(),
    val minScale: Double = 1.0,
    val maxScale: Double? = null,
    val interactions: MapInteractions = MapInteractions(),
    val availableLevels: Set<Int>? = null,
) {
    init {
        require(availableLevels == null || (availableLevels.isNotEmpty() &&
            availableLevels.all { it in pyramid.levels.min..pyramid.levels.max }))
        require(initialViewport.rotation.isFinite())
        require(initialViewport.center.isValid && initialViewport.scale.isFinite() && initialViewport.scale > 0)
        require(minScale.isFinite() && minScale > 0)
        require(maxScale == null || (maxScale.isFinite() && maxScale >= minScale))
        require(initialViewport.scale >= minScale && (maxScale == null || initialViewport.scale <= maxScale))
    }
}

fun interface TileSourceFactory { suspend fun open(): TileSource }

class TileLayer(val id: String, val source: TileSourceFactory, val opacity: Float = 1f, val visible: Boolean = true) {
    init { require(id.isNotBlank() && opacity.isFinite() && opacity in 0f..1f) }
}

sealed interface MapEvent {
    data class TileLoaded(val layerId: String, val key: TileKey) : MapEvent
    data class TileMissing(val layerId: String, val key: TileKey) : MapEvent
    data class ViewportChanged(val viewport: MapViewport, val visibleWindow: MapWindow? = null) : MapEvent
    data class Tap(val position: MapPoint) : MapEvent
    data class TileFailed(val layerId: String, val key: TileKey, val failure: TileReadFailure) : MapEvent
    data class Unavailable(val reason: MapUnavailableReason) : MapEvent
}


data class MapWindow(val left: Double, val top: Double, val right: Double, val bottom: Double)

class MapController {
    internal val adaptiveInertia = MutableStateFlow(false)

    private data class Commands(val current: CameraCommand? = null, val queued: List<CameraCommand> = emptyList())

    private val submitted = MutableStateFlow(0L)
    internal val inputRevision get() = submitted.value
    private val commandState = MutableStateFlow(Commands())
    private val wakeUp = Channel<Unit>(Channel.CONFLATED)
    internal val commands = flow<CameraCommand> {
        while (true) {
            val command = takeQueued()
            if (command == null) wakeUp.receive() else emit(command)
        }
    }
    private val resultChannel = Channel<CameraMoveResult>(Channel.UNLIMITED)
    val results = resultChannel.receiveAsFlow()

    fun zoomIn() = submit { CameraCommand.Zoom(2.0) }
    fun zoomOut() = submit { CameraCommand.Zoom(0.5) }
    fun moveTo(session: Long, requestId: Long, viewport: MapViewport) = submit { CameraCommand.Move(session, requestId, viewport) }

    /** Applies a programmatic pose without animation, viewport events or move results. */
    fun seek(session: Long, viewport: MapViewport) = submit { current ->
        CameraCommand.Seek(session, viewport, (current as? CameraCommand.Seek)?.batch ?: Any())
    }

    internal fun beginGesture() = submit { CameraCommand.Cancel(gesture = true) }

    fun cancelMove() = submit { CameraCommand.Cancel() }

    private fun submit(create: (CameraCommand?) -> CameraCommand?) {
        while (true) {
            val previous = commandState.value
            val command = create(previous.current) ?: return
            // A gesture or animated command supersedes queued work. Consecutive seeks form an ordered batch.
            val queued = if (command is CameraCommand.Seek && previous.current is CameraCommand.Seek) {
                previous.queued + command
            } else listOf(command)
            if (commandState.compareAndSet(previous, Commands(command, queued))) {
                submitted.value++
                report(previous.current, CameraMoveOutcome.CANCELLED, null)
                wakeUp.trySend(Unit)
                return
            }
        }
    }

    private fun takeQueued(): CameraCommand? {
        while (true) {
            val previous = commandState.value
            val next = previous.queued.firstOrNull() ?: return null
            if (commandState.compareAndSet(previous, previous.copy(queued = previous.queued.drop(1)))) return next
        }
    }

    internal fun isCurrent(command: CameraCommand): Boolean {
        val current = commandState.value.current
        return current === command ||
            (command is CameraCommand.Seek && (current as? CameraCommand.Seek)?.batch === command.batch)
    }

    internal fun finish(command: CameraCommand, outcome: CameraMoveOutcome, camera: MapCameraSnapshot? = null) {
        while (true) {
            val previous = commandState.value
            if (previous.current !== command) return
            if (commandState.compareAndSet(previous, previous.copy(current = null))) {
                report(command, outcome, camera)
                return
            }
        }
    }

    private fun report(command: CameraCommand?, outcome: CameraMoveOutcome, camera: MapCameraSnapshot?) {
        if (command is CameraCommand.Move) resultChannel.trySend(CameraMoveResult(command.requestId, command.session, outcome, camera))
    }

    internal fun retire(session: Long) = submit { current ->
        val currentSession = when (current) {
            is CameraCommand.Move -> current.session
            is CameraCommand.Seek -> current.session
            else -> null
        }
        if (currentSession == session) CameraCommand.Cancel() else null
    }
}

internal sealed interface CameraCommand {
    class Zoom(val factor: Double) : CameraCommand
    class Move(val session: Long, val requestId: Long, val viewport: MapViewport) : CameraCommand
    class Seek(val session: Long, val viewport: MapViewport, val batch: Any) : CameraCommand
    class Cancel(val gesture: Boolean = false) : CameraCommand
}

enum class CameraMoveOutcome { COMPLETED, CANCELLED, REJECTED }
data class CameraMoveResult(val requestId: Long, val session: Long, val outcome: CameraMoveOutcome, val camera: MapCameraSnapshot?)

enum class MapUnavailableReason { PYRAMID_DIMENSIONS, VIEWPORT_PRECISION, INITIALIZATION, SOURCE_CLEANUP }
