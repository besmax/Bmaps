/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.camera

import bes.max.bmaps.core.mapengine.MapViewport
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow

class MapController {
    internal val adaptiveInertia = MutableStateFlow(false)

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

    fun cancelMove() = submit { CameraCommand.Cancel() }

    /** Cancels only the named move, leaving later camera commands untouched. */
    fun cancelMoveIfCurrent(session: Long, requestId: Long) = submit { current ->
        if (current is CameraCommand.Move && current.session == session && current.requestId == requestId) {
            CameraCommand.Cancel()
        } else null
    }

    internal fun beginGesture() = submit { CameraCommand.Cancel(gesture = true) }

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

    private data class Commands(val current: CameraCommand? = null, val queued: List<CameraCommand> = emptyList())
}

internal sealed interface CameraCommand {
    class Zoom(val factor: Double) : CameraCommand
    class Move(val session: Long, val requestId: Long, val viewport: MapViewport) : CameraCommand
    class Seek(val session: Long, val viewport: MapViewport, val batch: Any) : CameraCommand
    class Cancel(val gesture: Boolean = false) : CameraCommand
}

enum class CameraMoveOutcome { COMPLETED, CANCELLED, REJECTED }
data class CameraMoveResult(val requestId: Long, val session: Long, val outcome: CameraMoveOutcome, val camera: MapCameraSnapshot?)
