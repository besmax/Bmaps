/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

private class Driver : DualDriver<String> {
    val events = mutableListOf<String>()
    var token = 10L
    var addStatus = 0
    var frameStatus = 0
    var first = emptyList<Long>()
    var second: List<Long>? = null

    override fun start(surface: String, width: Int, height: Int, scene: LongArray, gles: Boolean): Long {
        events += "start $surface $width $height $gles"
        first = scene.toList()
        return ++token
    }

    override fun add(owner: Long, surface: String, width: Int, height: Int): Int {
        events += "add $owner $surface $width $height"
        return addStatus
    }

    override fun remove(owner: Long): Int {
        events += "remove $owner"
        return 0
    }

    override fun resize(owner: Long, secondary: Boolean, width: Int, height: Int): Int {
        events += "resize $owner $secondary $width $height"
        return 0
    }

    override fun frame(owner: Long, primary: LongArray, secondary: LongArray?): Int {
        events += "frame $owner"
        first = primary.toList()
        second = secondary?.toList()
        return frameStatus
    }

    override fun stop(owner: Long): Int {
        events += "stop $owner"
        return 0
    }
}

fun main() {
    check(dualRequested("auto") && !dualRequested(null) && !dualRequested("gles"))
    val driver = Driver()
    val failures = mutableListOf<String>()
    val maps = DualController(driver) { stage, code -> failures += "$stage $code" }
    maps.changed(1, "bottom", 400, 0)
    check(!maps.draw() && driver.events.isEmpty())
    maps.changed(1, "bottom", 400, 200)
    maps.changed(1, "bottom", 400, 200)
    val initialBottom = driver.first
    maps.changed(0, "top", 300, 200)
    check(maps.draw())
    check(driver.events == listOf("start bottom 400 200 false", "add 11 top 300 200", "frame 11"))
    val initialTop = checkNotNull(driver.second)
    check(driver.first == initialBottom && initialBottom[5] == 20L && initialTop[5] == 10L)
    check(initialBottom[6] != initialTop[6] && initialTop[3] == 150L && initialBottom[4] == 100L)

    check(!maps.touch(0, "top", 9, 100, true))
    check(!maps.touch(1, "bottom", 380, 100, true))
    check(!maps.touch(0, "bottom", 30, 30, true))
    check(maps.draw() && driver.second == initialTop && driver.first == initialBottom)
    check(maps.touch(0, "top", 110, 40, true))
    check(maps.touch(0, "top", 125, 35, false))
    check(maps.draw() && driver.first == initialBottom)
    val movedTop = checkNotNull(driver.second)
    check(movedTop[0] > initialTop[0] && movedTop.slice(1..4) == listOf(-15L, 5L, 125L, 35L))
    check(maps.touch(1, "bottom", 30, 60, true))
    check(maps.touch(1, "bottom", 32, 63, false))
    check(maps.draw() && driver.second == movedTop)
    val movedBottom = driver.first
    check(movedBottom.slice(1..4) == listOf(-2L, -3L, 32L, 63L))

    driver.events.clear()
    maps.changed(0, "top", 600, 400)
    check(maps.draw() && driver.first == movedBottom)
    check(driver.second!!.slice(1..5) == listOf(-15L, 5L, 250L, 70L, 20L))
    maps.destroyed(0, "top")
    check(!maps.touch(0, "top", 60, 60, true))
    check(maps.draw() && driver.second == null && driver.first == movedBottom)
    maps.changed(0, "new", 300, 200)
    maps.destroyed(0, "top")
    check(!maps.touch(0, "top", 80, 80, true))
    check(maps.draw() && driver.second!!.slice(1..4) == movedTop.slice(1..4))
    check(driver.events == listOf("resize 11 true 600 400", "frame 11", "remove 11",
        "frame 11", "add 11 new 300 200", "frame 11"))

    driver.events.clear()
    maps.changed(1, "bottom", 500, 300)
    maps.destroyed(1, "bottom")
    check(driver.first.slice(1..4) == movedTop.slice(1..4))
    maps.changed(1, "next", 400, 200)
    check(maps.draw() && driver.second!!.slice(1..4) == movedBottom.slice(1..4))
    check(driver.events == listOf("resize 11 false 500 300", "stop 11",
        "start new 300 200 false", "add 12 next 400 200", "frame 12"))
    maps.changed(1, "next", 0, 0)
    check(driver.events.last() == "remove 12")
    driver.frameStatus = 4
    check(!maps.draw() && !maps.draw() && failures == listOf("frame 4"))
    maps.close()
    maps.close()
    check(driver.events.takeLast(2) == listOf("frame 12", "stop 12"))

    val retry = Driver()
    val both = DualController(retry) { stage, code -> failures += "$stage $code" }
    both.changed(0, "a", 1, 1)
    check(retry.first[5] == 0L)
    retry.addStatus = DualDriver.RETRY_GLES
    both.changed(1, "b", 50, 60)
    check(retry.events == listOf("start a 1 1 false", "add 11 b 50 60", "stop 11",
        "start a 1 1 true", "add 12 b 50 60", "stop 12"))
    check(!both.draw() && failures.last() == "add ${DualDriver.RETRY_GLES}")
    both.close()
}
