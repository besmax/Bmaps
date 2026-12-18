/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Position, magnification and orientation of the plane at the viewport center.
 *
 * @property centerX Horizontal center in world units, increasing to the right at zero rotation.
 * @property centerY Vertical center in world units, increasing downward at zero rotation.
 * @property pixelsPerUnit Positive physical pixels per world unit.
 * @property clockwiseDegrees Clockwise rotation of the displayed plane in degrees.
 */
data class Camera(val centerX: Double, val centerY: Double, val pixelsPerUnit: Double, val clockwiseDegrees: Double)

/**
 * Camera state after the last accepted command batch.
 *
 * @property version Native camera snapshot format version.
 * @property revision Sequence number incremented once per accepted batch.
 * @property camera Pose shared by all operations at this revision.
 * @property timestampNanos Caller-supplied timestamp of that batch, in nanoseconds.
 */
data class CameraSnapshot(val version: Int, val revision: Long, val camera: Camera, val timestampNanos: Long)

/** Screen axes point right and down. Anchors are pixel offsets from the viewport center. */
sealed interface CameraCommand {
    /**
     * Replaces the full camera pose.
     * @property camera Destination pose with finite components and a positive scale.
     */
    data class Set(val camera: Camera) : CameraCommand
    /**
     * Translates the displayed map in screen coordinates.
     * @property dxPixels Horizontal displacement in physical pixels, positive to the right.
     * @property dyPixels Vertical displacement in physical pixels, positive downward.
     */
    data class Pan(val dxPixels: Double, val dyPixels: Double) : CameraCommand
    /**
     * Changes magnification around the world point beneath the anchor.
     * @property anchorX Horizontal offset of the fixed screen point from the viewport center, in pixels.
     * @property anchorY Vertical offset of the fixed screen point from the viewport center, in pixels.
     * @property multiplier Finite positive scale factor. Values above one zoom in.
     */
    data class Pinch(val anchorX: Double, val anchorY: Double, val multiplier: Double) : CameraCommand
    /**
     * Rotates the map around the world point beneath the anchor.
     * @property anchorX Horizontal offset of the fixed screen point from the viewport center, in pixels.
     * @property anchorY Vertical offset of the fixed screen point from the viewport center, in pixels.
     * @property clockwiseDegrees Signed clockwise change in degrees.
     */
    data class Rotate(val anchorX: Double, val anchorY: Double, val clockwiseDegrees: Double) : CameraCommand
}

internal fun CameraCommand.isValid(): Boolean = when (this) {
    is CameraCommand.Set -> camera.centerX.isFinite() && camera.centerY.isFinite() &&
        camera.pixelsPerUnit.isFinite() && camera.pixelsPerUnit > 0 && camera.clockwiseDegrees.isFinite()
    is CameraCommand.Pan -> dxPixels.isFinite() && dyPixels.isFinite()
    is CameraCommand.Pinch -> anchorX.isFinite() && anchorY.isFinite() && multiplier.isFinite() && multiplier > 0
    is CameraCommand.Rotate -> anchorX.isFinite() && anchorY.isFinite() && clockwiseDegrees.isFinite()
}
