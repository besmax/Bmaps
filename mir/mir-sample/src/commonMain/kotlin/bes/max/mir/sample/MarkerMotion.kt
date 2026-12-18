/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

/** Viewport pixels, with clockwise rotation and uniform scale about the bottom center (x, y). */
data class MarkerPose(
    val x: Float,
    val y: Float,
    val scale: Float,
    val opacity: Float,
    val degrees: Float,
) {
    /** Tests the rectangle drawn with this pose. Width and height are unscaled pixels. */
    fun hitTest(screenX: Float, screenY: Float, width: Float, height: Float): Boolean {
        if (!x.isFinite() || !y.isFinite() || !degrees.isFinite() || !scale.isFinite() ||
            !opacity.isFinite() || !screenX.isFinite() || !screenY.isFinite() ||
            !width.isFinite() || !height.isFinite()) return false
        if (opacity <= 0f || scale <= 0f || width <= 0f || height <= 0f) return false

        val dx = (screenX - x) / scale
        val dy = (screenY - y) / scale
        val radians = (degrees % 360f) * PI / 180.0
        // Keep the inclusive edges exact at quarter turns.
        val quarterTurn = degrees % 90f == 0f
        val cosine = if (quarterTurn) round(cos(radians)) else cos(radians)
        val sine = if (quarterTurn) round(sin(radians)) else sin(radians)
        val localX = dx * cosine + dy * sine
        val localY = dy * cosine - dx * sine
        return abs(localX) <= width / 2 && localY >= -height && localY <= 0.0
    }
}

class MarkerMotion(initial: MarkerPose) {
    private var from = initial
    private var to = initial
    private var startNanos = 0L
    private var durationNanos = 0L

    fun retarget(target: MarkerPose, nowNanos: Long, durationNanos: Long) {
        require(durationNanos >= 0L)
        from = pose(nowNanos)
        to = target
        startNanos = nowNanos
        this.durationNanos = durationNanos
    }

    fun pose(nowNanos: Long): MarkerPose {
        if (durationNanos == 0L) return to
        val elapsed = nowNanos - startNanos
        if (elapsed <= 0L) return from
        if (elapsed >= durationNanos) return to

        val t = elapsed.toDouble() / durationNanos
        val progress = t * t * (3 - 2 * t)
        fun interpolate(a: Float, b: Float) = (a + (b.toDouble() - a) * progress).toFloat()

        return MarkerPose(
            x = interpolate(from.x, to.x),
            y = interpolate(from.y, to.y),
            scale = interpolate(from.scale, to.scale),
            opacity = interpolate(from.opacity, to.opacity),
            degrees = interpolate(from.degrees, to.degrees),
        )
    }
}
