/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir

import bes.max.mir.cinterop.*
import cnames.structs.mir_session
import kotlin.math.floor
import kotlinx.cinterop.*
import platform.posix.memset

internal fun submitCamera(
    handle: CPointer<mir_session>?,
    commands: List<CameraCommand>,
    timestampNanos: Long,
): MirResult<CameraSnapshot> = memScoped {
    val batch = allocArray<mir_camera_command>(commands.size)
    memset(batch, 0, commands.size.toULong() * sizeOf<mir_camera_command>().toULong())
    commands.forEachIndexed { index, command ->
        if (!batch[index].encode(command)) return MirResult.Err(MirError.InvalidArgument)
    }
    val out = alloc<mir_camera_snapshot>()
    mir_session_camera_submit(handle, batch, commands.size.toULong(), timestampNanos, out.ptr)
        .abiResult { out.snapshot() }
}

private fun mir_camera_command.encode(command: CameraCommand): Boolean {
    when (command) {
        is CameraCommand.Set -> {
            val camera = command.camera
            val tileX = floor(camera.centerX)
            val tileY = floor(camera.centerY)
            if (!tileX.fitsTile() || !tileY.fitsTile()) return false
            kind = MIR_CAMERA_SET
            val x = camera.centerX - tileX
            val y = camera.centerY - tileY
            center.tile_x = if (x == 1.0) tileX.toLong() + 1 else tileX.toLong()
            center.tile_y = if (y == 1.0) tileY.toLong() + 1 else tileY.toLong()
            center.fraction_x = if (x == 1.0) 0.0 else x
            center.fraction_y = if (y == 1.0) 0.0 else y
            pixels_per_unit = camera.pixelsPerUnit
            clockwise_degrees = camera.clockwiseDegrees
        }
        is CameraCommand.Pan -> {
            kind = MIR_CAMERA_PAN
            x = command.dxPixels
            y = command.dyPixels
        }
        is CameraCommand.Pinch -> {
            kind = MIR_CAMERA_PINCH
            x = command.anchorX
            y = command.anchorY
            multiplier = command.multiplier
        }
        is CameraCommand.Rotate -> {
            kind = MIR_CAMERA_ROTATE
            x = command.anchorX
            y = command.anchorY
            clockwise_degrees = command.clockwiseDegrees
        }
    }
    return true
}

// Long.MAX_VALUE rounds up to 2^63 as a Double.
private fun Double.fitsTile() = this >= Long.MIN_VALUE.toDouble() && this < -Long.MIN_VALUE.toDouble()

internal fun mir_camera_snapshot.snapshot() = CameraSnapshot(
    version.toInt(),
    revision,
    Camera(center.tile_x + center.fraction_x, center.tile_y + center.fraction_y, pixels_per_unit, clockwise_degrees),
    timestamp_nanos,
)
