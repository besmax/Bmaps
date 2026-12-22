/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.tiles

internal data class MotionSample(val saturated: Boolean, val benefit: Boolean, val pressure: Boolean)

/** A complete active interval, never a timer. Counts are cumulative within one load plan. */
internal class MotionWindows {
    private var start = -1L
    private var direction = 0
    private var completed = 0
    private var frames = 0
    private var gaps = 0
    private var rate = 0.0
    private var busy = false

    fun reset() {
        start = -1L
        rate = 0.0
    }

    fun sample(ms: Long, mode: Int, useful: Int, submissions: Int, late: Int, saturated: Boolean): MotionSample? {
        val duration = ms - start
        val continuous = start >= 0 && mode == direction && duration in 0..500 &&
            useful >= completed && submissions >= frames && late >= gaps
        busy = busy && saturated
        if (continuous && duration < 250) return null
        val count = submissions - frames
        val delayed = late - gaps
        val pressure = continuous && count >= 4 && delayed * 5 >= count
        val next = if (continuous && count >= 4 && delayed == 0 && busy) (useful - completed).toDouble() / duration else 0.0
        val sample = MotionSample(busy, rate > 0.0 && next > rate * 1.05, pressure)
        rate = next
        start = ms
        direction = mode
        completed = useful
        frames = submissions
        gaps = late
        busy = saturated
        return sample.takeIf { continuous }
    }
}

internal data class DeviceLoad(val hot: Boolean = false, val powerSave: Boolean = false, val lowMemory: Boolean = false)

@androidx.compose.runtime.Composable
internal expect fun deviceLoadProbe(): () -> DeviceLoad

enum class TileConstraint { Heat, Memory, Upload, Power, Output }

internal class FeedbackBudget(private val probe: () -> DeviceLoad) {
    var reason: TileConstraint? = null
        private set
    private var lastUpload = -250L
    private var checkedAt = -1L
    private var load = DeviceLoad()

    fun limit(ms: Long, ceiling: Int, bytes: Long, headroom: Long, waiting: Boolean): Int {
        require(bytes > 0 && headroom >= bytes)
        if (checkedAt < 0 || ms - checkedAt >= 500) {
            load = probe()
            checkedAt = ms
        }
        if (waiting) lastUpload = ms
        val slots = minOf(ceiling.toLong(), headroom / bytes).toInt()
        reason = when {
            load.hot -> TileConstraint.Heat
            load.lowMemory -> TileConstraint.Memory
            ms - lastUpload < 250 -> TileConstraint.Upload
            load.powerSave && slots > 2 -> TileConstraint.Power
            slots < ceiling -> TileConstraint.Output
            else -> null
        }
        return when (reason) {
            TileConstraint.Heat, TileConstraint.Memory, TileConstraint.Upload -> 1
            TileConstraint.Power -> 2
            else -> slots
        }
    }
}
