/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Finite planar coordinate. The operation receiving it determines its coordinate space.
 * @property x Horizontal component, in world units or physical pixels.
 * @property y Vertical component, in the same units as [x].
 */
data class ScenePoint(val x: Double, val y: Double) {
    init { require(x.isFinite() && y.isFinite()) }
}

/**
 * Projection between the caller’s world plane and an absolute top-left pixel coordinate system.
 * @property camera Finite center and rotation, with a positive finite scale in pixels per world unit.
 * @property width Positive drawing width in physical pixels.
 * @property height Positive drawing height in physical pixels.
 */
data class SceneViewport(val camera: Camera, val width: Int, val height: Int) {
    init { require(width > 0 && height > 0 && CameraCommand.Set(camera).isValid()) }

    private val angle = (camera.clockwiseDegrees % 360.0) * PI / 180.0
    private val c = cos(angle)
    private val s = sin(angle)

    /** Maps [point] from world units to absolute physical pixels, including camera rotation. */
    fun project(point: ScenePoint): ScenePoint {
        val x = (point.x - camera.centerX) * camera.pixelsPerUnit
        val y = (point.y - camera.centerY) * camera.pixelsPerUnit
        return ScenePoint(width * .5 + c*x - s*y, height * .5 + s*x + c*y)
    }

    /** Maps an absolute viewport [pixel] back to the world plane. Accepts points outside the viewport. */
    fun unproject(pixel: ScenePoint): ScenePoint = offset(pixel.x - width * .5, pixel.y - height * .5)

    private fun offset(x: Double, y: Double) = ScenePoint(
        camera.centerX + (x*c + y*s) / camera.pixelsPerUnit,
        camera.centerY + (y*c - x*s) / camera.pixelsPerUnit,
    )

    /**
     * Returns a viewport with [command] applied. Pinch and rotation anchors are physical-pixel offsets
     * from the viewport center. Nonfinite commands or a nonpositive resulting scale are rejected.
     */
    fun apply(command: CameraCommand): SceneViewport {
        require(command.isValid())
        return when (command) {
            is CameraCommand.Set -> copy(camera = command.camera)
            is CameraCommand.Pan -> {
                val point = offset(-command.dxPixels, -command.dyPixels)
                copy(camera = camera.copy(centerX = point.x, centerY = point.y))
            }
            is CameraCommand.Pinch -> anchored(command.anchorX, command.anchorY,
                camera.copy(pixelsPerUnit = camera.pixelsPerUnit * command.multiplier))
            is CameraCommand.Rotate -> anchored(command.anchorX, command.anchorY,
                camera.copy(clockwiseDegrees = camera.clockwiseDegrees + command.clockwiseDegrees))
        }
    }

    private fun anchored(x: Double, y: Double, next: Camera): SceneViewport {
        val anchor = offset(x, y)
        val center = copy(camera = next.copy(centerX = anchor.x, centerY = anchor.y)).offset(-x, -y)
        return copy(camera = next.copy(centerX = center.x, centerY = center.y))
    }
}
