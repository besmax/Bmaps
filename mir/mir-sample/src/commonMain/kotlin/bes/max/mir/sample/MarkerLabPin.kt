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

internal const val FlightMs = 400

internal class LabViewport {
    var pin by mutableStateOf(LabPin(0f, 0f))
        private set
    private var width = 0
    private var height = 0

    fun resize(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        if (width == 0) {
            pin = LabPin(w * .39f, h * .6f).apply { show(true) }
        } else {
            pin.resize(w.toFloat() / width, h.toFloat() / height)
        }
        width = w
        height = h
    }
}

internal class LabPin(x: Float, y: Float) {
    var pose by mutableStateOf(MarkerPose(x, y, 0f, 0f, -24f))
        private set
    var flight by mutableStateOf(0)
        private set
    var visible by mutableStateOf(false)
        private set

    private var start = pose
    private var destination = pose
    private var motion = MarkerMotion(pose)
    private var tilt = 8f

    fun show(visible: Boolean) {
        this.visible = visible
        val amount = if (visible) 1f else 0f
        fly(pose.copy(scale = amount, opacity = amount, degrees = if (visible) 0f else -24f))
    }

    fun move(x: Float, y: Float) {
        visible = true
        tilt = -tilt
        fly(MarkerPose(x, y, 1f, 1f, tilt))
    }

    fun resize(horizontal: Float, vertical: Float) {
        fun MarkerPose.resized() = copy(x = x * horizontal, y = y * vertical)
        start = start.resized()
        destination = destination.resized()
        pose = pose.resized()
        motion = MarkerMotion(start).apply { retarget(destination, 0, FlightMs * 1_000_000L) }
    }

    fun resume() = fly(destination)

    private fun fly(target: MarkerPose) {
        start = pose
        destination = target
        motion = MarkerMotion(pose).apply { retarget(target, 0, FlightMs * 1_000_000L) }
        flight++
    }

    fun sample(ms: Int, composeProgress: Float? = null) {
        val frame = motion.pose(ms * 1_000_000L)
        pose = when (composeProgress) {
            null -> frame
            1f -> frame.copy(scale = destination.scale, opacity = destination.opacity)
            else -> frame.copy(
                scale = start.scale + (destination.scale - start.scale) * composeProgress,
                opacity = start.opacity + (destination.opacity - start.opacity) * composeProgress,
            )
        }
    }
}
