/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isFinite
import bes.max.mir.CameraCommand
import bes.max.mir.CameraSnapshot
import bes.max.mir.MirResult
import bes.max.mir.SurfaceToken
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class InteractiveSession(
    private val attach: (SurfaceToken, Int, Int) -> MirResult<Unit>,
    private val detach: () -> MirResult<Unit>,
    private val snapshot: () -> MirResult<CameraSnapshot>,
    private val submit: (List<CameraCommand>, Long) -> MirResult<CameraSnapshot>,
    close: suspend () -> MirResult<Unit>,
) : SampleSurface {
    private val closeSession = close
    private var attachment: Attachment? = null
    private var closed = false

    var frame: ProbeFrame? by mutableStateOf(null)
        private set

    override fun available(token: SurfaceToken, width: Int, height: Int) {
        if (closed) return
        if (width <= 0 || height <= 0) {
            unavailable(token)
            return
        }

        val current = attachment
        if (current?.token === token && current.width == width && current.height == height && frame != null) return
        if (!detachSurface() || attach(token, width, height) is MirResult.Err) return

        val next = Attachment(token, width, height)
        attachment = next
        updateFrame(snapshot(), next)
    }

    override fun currentFrame(token: SurfaceToken): ProbeFrame? =
        if (attachment?.token === token && !closed) frame else null

    override fun unavailable(token: SurfaceToken) {
        if (!closed && attachment?.token === token) detachSurface()
    }

    fun transform(centroid: Offset, pan: Offset, zoom: Float, rotation: Float, timestamp: Long) {
        val surface = attachment ?: return
        if (frame == null) return
        val anchorX = centroid.x.toDouble() - surface.width / 2.0
        val anchorY = centroid.y.toDouble() - surface.height / 2.0
        // detectTransformGestures supplies the previous centroid. Move that anchor after transforming it.
        val commands = buildList {
            if (centroid.isFinite && zoom.isFinite() && zoom > 0f && zoom != 1f) {
                add(CameraCommand.Pinch(anchorX, anchorY, zoom.toDouble()))
            }
            if (centroid.isFinite && rotation.isFinite() && rotation != 0f) {
                add(CameraCommand.Rotate(anchorX, anchorY, rotation.toDouble()))
            }
            if (pan.isFinite && pan != Offset.Zero) add(CameraCommand.Pan(pan.x.toDouble(), pan.y.toDouble()))
        }
        if (commands.isNotEmpty()) updateFrame(submit(commands, timestamp), surface)
    }

    suspend fun close() {
        if (closed) return
        closed = true
        try {
            detachSurface()
        } finally {
            attachment = null
            closeSession()
        }
    }

    private fun detachSurface(): Boolean {
        frame = null
        if (attachment != null && detach() is MirResult.Err) return false
        attachment = null
        return true
    }

    private fun updateFrame(result: MirResult<CameraSnapshot>, surface: Attachment) {
        if (result is MirResult.Ok) frame = projectMarker(result.value, surface)
    }

    private fun projectMarker(snapshot: CameraSnapshot, surface: Attachment): ProbeFrame {
        val camera = snapshot.camera
        val dx = (48.0 - camera.centerX) * camera.pixelsPerUnit
        val dy = -camera.centerY * camera.pixelsPerUnit
        val angle = (camera.clockwiseDegrees % 360.0) * (PI / 180.0)
        val x = surface.width / 2.0 + dx * cos(angle) - dy * sin(angle)
        val y = surface.height / 2.0 + dx * sin(angle) + dy * cos(angle)
        return ProbeFrame(snapshot.timestampNanos, x.toFloat(), y.toFloat())
    }

    private class Attachment(val token: SurfaceToken, val width: Int, val height: Int)
}
