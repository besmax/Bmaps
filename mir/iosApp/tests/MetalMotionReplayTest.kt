/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

fun main() {
    check(metalMotion(listOf("m27")) == Motion.Pan)
    check(metalMotion(listOf("m27", "Zoom-other")) == Motion.Pan)
    val replay = MetalMotionReplay()
    var revision = 0L
    for (motion in Motion.entries) {
        check(metalMotion(listOf("m27", motion.name, "alternate")) == motion)
        for ((width, height) in listOf(801 to 605, 1206 to 2622, 103 to 92, 40 to 33)) {
            for (ms in listOf(0L, 1, 17, 250, 500, 750, 1000, 1500, 2000, 5917, 32123)) {
                val elapsed = ms * 1_000_000
                val expected = reference(motion, 0, elapsed, width, height)
                val input = 9_000_000_000L + ++revision
                val alternate = revision % 2 == 0L
                val frame = replay.sample(motion, elapsed, width, height, input, alternate)
                check(frame.width == width && frame.height == height && frame.alternate == alternate)
                check(frame.revision == revision && frame.inputNanos == input)
                check(frame.marker.timestampNanos == input)
                val rotates = motion == Motion.Rotation || motion == Motion.Combined
                val zooms = motion == Motion.Zoom || motion == Motion.Combined
                val degrees = if (rotates) ms * 0.09 else 0.0
                check(abs((frame.degrees - degrees) % 360.0).let { it < 1e-8 || it > 359.99999999 })
                check(frame.scale in 0.5..2.0)
                if (!zooms || ms == 1000L) check(frame.scale == 1.0)
                if (zooms && ms == 500L) check(frame.scale == 2.0)
                if (zooms && ms == 1500L) check(frame.scale == 0.5)
                val radians = degrees * kotlin.math.PI / 180
                val x = width / 2.0 - frame.scale * (frame.centerX * cos(radians) - frame.centerY * sin(radians))
                val y = height / 2.0 - frame.scale * (frame.centerX * sin(radians) + frame.centerY * cos(radians))
                check(abs(x - expected.x) < 0.001 && abs(y - expected.y) < 0.001)
                check(abs(frame.marker.x - x) < 0.001 && abs(frame.marker.y - y) < 0.001)
                println("$width $height $revision $input ${frame.centerX} ${frame.centerY} " +
                    "${frame.scale} ${frame.degrees} ${expected.x} ${expected.y}")
            }
        }
    }
}
