/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.camera

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerId
import kotlin.math.abs
import kotlin.math.roundToInt

/** One touch sequence. Reserve parallel motion until pinch, twist or pan wins. */
class MapTiltGesture(private val slop: Float, height: Int, private val initial: Int) {
    private val degreesPerPixel = 110f / height.coerceAtLeast(1)
    private var angle = initial.toFloat()
    private var last = 0f
    internal var waiting = false
        private set
    private var active = false
    private var rejected = false
    private var finished = false
    private var origins: Map<PointerId, Offset>? = null

    internal val pitch get() = angle.roundToInt()

    fun intercept(event: PointerEvent, onPitch: (Int) -> Unit): Boolean {
        val count = event.changes.count { it.pressed }
        waiting = false
        if (rejected) return false
        if (!finished && count > 2) {
            if (pitch != initial) onPitch(initial)
            finished = true
        }
        if (count < 2) {
            if (active) finished = true
            origins = null
        }
        if (!finished) {
            if (count != 2) return false
            val fingers = event.changes.filter { it.pressed }
            val start = origins ?: fingers.associate { it.id to it.position }.also { origins = it }
            if (fingers.any { it.id !in start }) finished = true
            else {
                val previous = pitch
                fun delta(i: Int) = fingers[i].position - start.getValue(fingers[i].id)
                if (!update(delta(0), delta(1))) return false
                waiting = !active
                if (pitch != previous) onPitch(pitch)
            }
        }
        event.changes.forEach { it.consume() }
        return true
    }

    internal fun update(first: Offset, second: Offset): Boolean {
        if (rejected) return false
        if (!active) {
            val spread = (first - second).getDistance()
            val horizontal = maxOf(abs(first.x), abs(second.x))
            val vertical = minOf(abs(first.y), abs(second.y))
            if (spread > 2 * slop || horizontal > maxOf(slop, vertical * .5f) ||
                first.y * second.y <= 0 && spread > slop) {
                rejected = true
                return false
            }
            if (vertical < slop || first.y * second.y <= 0) return true
            active = true
        }
        val y = (first.y + second.y) * .5f
        angle = (angle + (last - y) * degreesPerPixel).coerceIn(0f, 55f)
        last = y
        return true
    }
}
