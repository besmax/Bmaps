/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import bes.max.mir.Camera
import bes.max.mir.CameraSnapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin

internal fun metalMotion(arguments: List<*>) = Motion.entries.firstOrNull { it.name in arguments } ?: Motion.Pan

class MetalMotionFrame internal constructor(
    val width: Int,
    val height: Int,
    val alternate: Boolean,
    private val snapshot: CameraSnapshot,
) {
    val revision get() = snapshot.revision
    val inputNanos get() = snapshot.timestampNanos
    val centerX get() = snapshot.camera.centerX
    val centerY get() = snapshot.camera.centerY
    val scale get() = snapshot.camera.pixelsPerUnit
    val degrees get() = snapshot.camera.clockwiseDegrees

    internal val marker: ProbeFrame = projectOrigin()

    private fun projectOrigin(): ProbeFrame {
        val angle = degrees * PI / 180
        val x = width / 2.0 - scale * (centerX * cos(angle) - centerY * sin(angle))
        val y = height / 2.0 - scale * (centerX * sin(angle) + centerY * cos(angle))
        return ProbeFrame(inputNanos, x.toFloat(), y.toFloat())
    }
}

internal class MetalMotionReplay {
    private var revision = 0L

    fun sample(
        motion: Motion,
        elapsedNanos: Long,
        width: Int,
        height: Int,
        inputNanos: Long,
        alternate: Boolean,
    ): MetalMotionFrame {
        val target = reference(motion, 0, elapsedNanos, width, height)
        val seconds = elapsedNanos / 1e9
        val combined = motion == Motion.Combined
        val degrees = if (combined || motion == Motion.Rotation) seconds * 90 % 360 else 0.0
        val scale = if (combined || motion == Motion.Zoom) {
            2.0.pow(1 - abs((seconds * 2 + 1) % 4 - 2))
        } else 1.0

        // Solve for the camera that puts the fixed world origin on the M15 trajectory.
        val angle = degrees * PI / 180
        val dx = (width / 2.0 - target.x) / scale
        val dy = (height / 2.0 - target.y) / scale
        val camera = Camera(
            canonical(dx * cos(angle) + dy * sin(angle)),
            canonical(dy * cos(angle) - dx * sin(angle)),
            scale,
            degrees,
        )
        return MetalMotionFrame(width, height, alternate, CameraSnapshot(1, ++revision, camera, inputNanos))
    }

    // Drop subpixel trig noise at tile boundaries before encoding signed floor tiles.
    private fun canonical(value: Double) = round(value * 1e9) / 1e9
}
