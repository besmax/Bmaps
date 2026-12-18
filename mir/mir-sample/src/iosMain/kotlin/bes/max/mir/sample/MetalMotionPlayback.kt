/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

internal class MetalMotionPlayback(initial: Motion, initialAlternate: Boolean) {
    private val replay = MetalMotionReplay()
    private var width = 0
    private var height = 0
    private var start: Long? = null
    private var elapsed = 0L
    var motion = initial
        private set
    var alternate = initialAlternate
        private set
    var paused = false
        private set

    fun resize(width: Int, height: Int, inputNanos: Long): MetalMotionFrame? {
        this.width = width
        this.height = height
        return restart(inputNanos)
    }

    fun toggleMode(inputNanos: Long): MetalMotionFrame? {
        alternate = !alternate
        return restart(inputNanos)
    }

    fun nextMotion(inputNanos: Long): MetalMotionFrame? {
        motion = Motion.entries[(motion.ordinal + 1) % Motion.entries.size]
        return restart(inputNanos)
    }

    fun togglePause(inputNanos: Long): MetalMotionFrame? {
        paused = !paused
        return restart(inputNanos)
    }

    fun tick(frameNanos: Long, inputNanos: Long): MetalMotionFrame? {
        if (paused || width <= 0 || height <= 0) return null
        val origin = start ?: frameNanos.also { start = it }
        elapsed = (frameNanos - origin).coerceAtLeast(0)
        return sample(inputNanos)
    }

    private fun restart(inputNanos: Long): MetalMotionFrame? {
        start = null
        if (!paused) elapsed = 0
        return sample(inputNanos)
    }

    private fun sample(inputNanos: Long) = if (width > 0 && height > 0) {
        replay.sample(motion, elapsed, width, height, inputNanos, alternate)
    } else null
}
