/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

fun main() {
    val events = mutableListOf<String>()
    val driver = object : DualDriver<String> {
        override fun start(surface: String, width: Int, height: Int, scene: LongArray, gles: Boolean): Long {
            events += "start $surface"
            return 15L
        }

        override fun stop(owner: Long): Int {
            events += "stop $owner"
            return 2
        }

        override fun add(owner: Long, surface: String, width: Int, height: Int) = error("unexpected add")
        override fun remove(owner: Long) = error("unexpected remove")
        override fun resize(owner: Long, secondary: Boolean, width: Int, height: Int) = error("unexpected resize")
        override fun frame(owner: Long, primary: LongArray, secondary: LongArray?) = error("unexpected frame")
    }
    val maps = DualController(driver) { stage, code -> events += "$stage failed $code" }
    maps.changed(0, "original", 320, 180)
    maps.changed(0, "replacement", 320, 180)
    maps.changed(1, "peer", 320, 180)
    maps.close()
    check(events == listOf("start original", "stop 15", "stop failed 2")) { events }
    check(!maps.draw())
}
