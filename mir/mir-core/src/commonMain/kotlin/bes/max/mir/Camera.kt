/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

data class Camera(val centerX: Double, val centerY: Double, val pixelsPerUnit: Double, val clockwiseDegrees: Double)

data class CameraSnapshot(val version: Int, val revision: Long, val camera: Camera, val timestampNanos: Long)

/** Screen axes point right and down. Anchors are pixel offsets from the viewport center. */
sealed interface CameraCommand {
    data class Set(val camera: Camera) : CameraCommand
    data class Pan(val dxPixels: Double, val dyPixels: Double) : CameraCommand
    data class Pinch(val anchorX: Double, val anchorY: Double, val multiplier: Double) : CameraCommand
    data class Rotate(val anchorX: Double, val anchorY: Double, val clockwiseDegrees: Double) : CameraCommand
}

internal fun CameraCommand.isValid(): Boolean = when (this) {
    is CameraCommand.Set -> camera.centerX.isFinite() && camera.centerY.isFinite() &&
        camera.pixelsPerUnit.isFinite() && camera.pixelsPerUnit > 0 && camera.clockwiseDegrees.isFinite()
    is CameraCommand.Pan -> dxPixels.isFinite() && dyPixels.isFinite()
    is CameraCommand.Pinch -> anchorX.isFinite() && anchorY.isFinite() && multiplier.isFinite() && multiplier > 0
    is CameraCommand.Rotate -> anchorX.isFinite() && anchorY.isFinite() && clockwiseDegrees.isFinite()
}
