/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import java.util.Locale

private data class Properties(val scale: Float, val opacity: Float)

private class PropertySink {
    private val poses = arrayOfNulls<Properties>(2)
    var updates = 0
        private set

    fun update(id: Int, scale: Float, opacity: Float) {
        poses[id] = Properties(scale, opacity)
        updates++
    }

    fun draw(time: Long) {
        poses.forEachIndexed { id, pose ->
            val p = checkNotNull(pose)
            System.out.printf(Locale.ROOT, "%d %d %.6f %.6f%n", time, id, p.scale, p.opacity)
        }
    }
}

fun main() {
    fun pose(scale: Float, opacity: Float) = MarkerPose(0f, 0f, scale, opacity, 0f)
    val markers = arrayOf(MarkerMotion(pose(1f, 0f)), MarkerMotion(pose(2f, 1f)))
    val sink = PropertySink()
    generateSequence(::readlnOrNull).forEach { line ->
        val fields = line.split(' ')
        when (fields.first()) {
            "target" -> markers[fields[1].toInt()].retarget(
                pose(fields[4].toFloat(), fields[5].toFloat()), fields[2].toLong(), fields[3].toLong(),
            )
            "frame" -> {
                val time = fields[1].toLong()
                markers.forEachIndexed { id, marker ->
                    val pose = marker.pose(time)
                    sink.update(id, pose.scale, pose.opacity)
                }
                sink.draw(time)
            }
            else -> error(line)
        }
    }
    println("kotlin property updates ${sink.updates}")
}
