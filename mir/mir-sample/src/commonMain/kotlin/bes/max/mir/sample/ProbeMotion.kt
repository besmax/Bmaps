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
import kotlin.math.pow
import kotlin.math.sin

enum class Motion { Pan, Zoom, Rotation, Combined }

data class ProbeFrame(val timestampNanos: Long, val x: Float, val y: Float)

private fun bounce(distance: Double, limit: Double): Double =
    limit - abs((distance + limit) % (4 * limit) - 2 * limit)

fun reference(motion: Motion, start: Long, now: Long, width: Int, height: Int): ProbeFrame {
    val seconds = (now - start) / 1e9
    val combined = motion == Motion.Combined
    val base = minOf(48.0, ((minOf(width, height) / 2.0 - 20) / 2).coerceAtLeast(0.0))
    val limit = width / 2.0 - 20 - if (combined) base * 2 else 0.0
    val pan = if ((combined || motion == Motion.Pan) && limit > 0) bounce(seconds * 1000, limit) else 0.0
    val angle = if (combined || motion == Motion.Rotation) seconds * PI / 2 else 0.0
    val zoom = if (combined || motion == Motion.Zoom) bounce(seconds * 2, 1.0) else 0.0
    val radius = if (motion == Motion.Pan) 0.0 else base * 2.0.pow(zoom)
    return ProbeFrame(now, (width / 2.0 + pan + radius * cos(angle)).toFloat(),
        (height / 2.0 + radius * sin(angle)).toFloat())
}

enum class MotionPath(val scene: Int = 0) { Live, Late, Gpu, Base, Raster(1), Clips(2), Polygon(6), Track(5), Unique(4), Shared(3) }

class SubmissionQueue<T : Any>(private val path: MotionPath) {
    private var previous: T? = null

    fun submit(sample: T, reset: Boolean = false): T {
        val prior = previous
        previous = sample
        return if (!reset && path == MotionPath.Late && prior != null) prior else sample
    }
}
