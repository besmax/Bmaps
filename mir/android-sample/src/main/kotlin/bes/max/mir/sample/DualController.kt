/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.math.roundToLong

internal fun dualRequested(choice: String?): Boolean = choice == "auto"

internal interface DualDriver<S : Any> {
    fun start(surface: S, width: Int, height: Int, scene: LongArray, gles: Boolean): Long
    fun add(owner: Long, surface: S, width: Int, height: Int): Int
    fun remove(owner: Long): Int
    fun resize(owner: Long, secondary: Boolean, width: Int, height: Int): Int
    fun frame(owner: Long, primary: LongArray, secondary: LongArray?): Int
    fun stop(owner: Long): Int

    companion object {
        const val RETRY_GLES = -1
    }
}

private class MapPane<S : Any>(private val divisor: Int, private val tint: Long) {
    var surface: S? = null
    var width = 0
    var height = 0
    private var revision = 1L
    private var centerX = 0L
    private var centerY = 0L
    private var markerX = 0.5
    private var markerY = 0.5
    private var dragging = false
    private var lastX = 0
    private var lastY = 0
    private val inset get() = minOf(width, height) / divisor

    // Same order as MapScene in android_coordinator.hpp. Reuse the buffer between frame ticks.
    val scene = LongArray(7)

    fun attach(next: S, w: Int, h: Int) {
        surface = next
        width = w
        height = h
        dragging = false
        publish()
    }

    fun touch(x: Int, y: Int, down: Boolean): Boolean {
        if (down) dragging = false
        if (x !in inset until width - inset || y !in inset until height - inset) {
            dragging = false
            return false
        }
        if (!down) {
            if (!dragging) return false
            centerX += lastX - x
            centerY += lastY - y
        }
        dragging = true
        lastX = x
        lastY = y
        markerX = x.toDouble() / width
        markerY = y.toDouble() / height
        publish()
        return true
    }

    private fun publish() {
        scene[0] = revision++
        scene[1] = centerX
        scene[2] = centerY
        scene[3] = (markerX * width).roundToLong().coerceIn(0L, width - 1L)
        scene[4] = (markerY * height).roundToLong().coerceIn(0L, height - 1L)
        scene[5] = inset.toLong()
        scene[6] = tint
    }
}

internal class DualController<S : Any>(
    private val driver: DualDriver<S>,
    private val failure: (String, Int) -> Unit,
) {
    private val panes = listOf(MapPane<S>(20, 0xffca91), MapPane<S>(10, 0x8acaff))
    private var primary: MapPane<S>? = null
    private var owner = 0L
    private var closed = false
    private var gles = false

    fun changed(index: Int, next: S, width: Int, height: Int) {
        if (closed) return
        val pane = panes[index]
        if (width <= 0 || height <= 0) {
            destroyed(index, next)
            return
        }
        val old = pane.surface
        if (old === next) {
            if (width == pane.width && height == pane.height) return
            pane.attach(next, width, height)
            if (owner != 0L) checkStatus("resize", driver.resize(owner, pane !== primary, width, height))
            return
        }
        if (old != null) {
            destroyed(index, old)
            if (closed) return
        }
        pane.attach(next, width, height)
        if (owner == 0L) {
            start(pane)
            other(pane)?.let { add(it) }
        } else {
            add(pane)
        }
    }

    fun destroyed(index: Int, surface: S) {
        val pane = panes[index]
        if (closed || pane.surface !== surface) return
        pane.surface = null
        if (owner == 0L) return
        if (primary === pane) {
            // M21 can only replace the primary native window by starting a new owner.
            if (stop()) other(pane)?.let { start(it) }
        } else {
            checkStatus("remove", driver.remove(owner))
        }
    }

    fun touch(index: Int, surface: S, x: Int, y: Int, down: Boolean): Boolean {
        val pane = panes[index]
        return owner != 0L && pane.surface === surface && pane.touch(x, y, down)
    }

    fun draw(): Boolean {
        val first = primary ?: return false
        return checkStatus("frame", driver.frame(owner, first.scene, other(first)?.scene))
    }

    fun close() {
        closed = true
        stop()
        panes.forEach { it.surface = null }
    }

    private fun other(pane: MapPane<S>): MapPane<S>? =
        panes.firstOrNull { it !== pane && it.surface != null }

    private fun start(pane: MapPane<S>) {
        owner = driver.start(checkNotNull(pane.surface), pane.width, pane.height, pane.scene, gles)
        if (owner != 0L) primary = pane
    }

    private fun add(pane: MapPane<S>) {
        val first = primary ?: return
        val surface = checkNotNull(pane.surface)
        val code = driver.add(owner, surface, pane.width, pane.height)
        if (code == DualDriver.RETRY_GLES && !gles) {
            if (!stop()) return
            gles = true
            start(first)
            if (owner != 0L) checkStatus("add", driver.add(owner, surface, pane.width, pane.height))
        } else {
            checkStatus("add", code)
        }
    }

    private fun checkStatus(stage: String, code: Int): Boolean {
        if (code == 0) return true
        failure(stage, code)
        stop()
        return false
    }

    private fun stop(): Boolean {
        if (owner == 0L) return true
        val code = driver.stop(owner)
        owner = 0L
        primary = null
        if (code != 0) {
            closed = true
            failure("stop", code)
        }
        return code == 0
    }
}
