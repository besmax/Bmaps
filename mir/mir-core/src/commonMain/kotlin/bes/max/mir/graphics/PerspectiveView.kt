/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint
import kotlin.math.*

/**
 * Experimental projection of a camera-relative raster plane with a 45 degree vertical field of view.
 * Coordinates are absolute physical pixels after bearing, with positive y down and heights up.
 * @property width Physical viewport width.
 * @property height Physical viewport height.
 * @property pitch Tilt from overhead in whole degrees.
 */
class PerspectiveView(val width: Int, val height: Int, val pitch: Int) {
    init {
        require(width in 1..65535 && height in 1..65535 && pitch in 0..55)
    }

    private val sine = sin(pitch * PI / 180)
    private val cosine = cos(pitch * PI / 180)
    private val focal = height * .5 / tan(PI / 8)

    /** Projects [point] at [elevation] pixels, returning null outside the eye depth interval. */
    fun project(point: ScenePoint, elevation: Double = 0.0): ScenePoint? {
        val y = point.y - height * .5
        val depth = 1 - (y * sine + elevation * cosine) / focal
        if (depth !in .0625..4.0) return null
        return pixel((point.x - width * .5) / depth, (y * cosine - elevation * sine) / depth)
    }

    /** Intersects [screen] with the plane at [elevation] pixels. Parallel and clipped rays miss. */
    fun ground(screen: ScenePoint, elevation: Double = 0.0): ScenePoint? {
        val y = screen.y - height * .5
        val divisor = cosine + y * sine / focal
        if (divisor == 0.0) return null
        val depth = (cosine - elevation / focal) / divisor
        if (depth !in .0625..4.0) return null
        return pixel((screen.x - width * .5) * depth, (y * depth + elevation * sine) / cosine)
    }

    internal class Ray(val x: Double, val y: Double, val z: Double, val dx: Double, val dy: Double, val dz: Double)

    internal fun ray(screen: ScenePoint): Ray {
        val y = screen.y - height*.5
        return Ray(width*.5, height*.5 + focal*sine, focal*cosine, screen.x - width*.5,
            y*cosine - focal*sine, -y*sine - focal*cosine)
    }

    private fun pixel(x: Double, y: Double) =
        if (x.isFinite() && y.isFinite()) ScenePoint(x + width * .5, y + height * .5) else null

    /** Tilts [frame] as one plane. Zero pitch keeps the ordinary raster path. */
    fun compose(frame: GraphicsFrame): ComposedFrame {
        require(frame.width == width && frame.height == height)
        return ComposedFrame(frame, if (pitch == 0) intArrayOf() else intArrayOf(-4, 1, pitch, width, height))
    }
}
