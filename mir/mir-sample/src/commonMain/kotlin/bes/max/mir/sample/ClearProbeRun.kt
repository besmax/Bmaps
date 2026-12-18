/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

internal enum class ProbePhase { START, ADD, REPLACE, RESTART, LOSS }

enum class ClearProbeAction(val extra: String, val backend: Int, vararg phases: ProbePhase) {
    INSPECT("inspect", 0),
    VULKAN_SURFACES("vulkan-surfaces", 1, ProbePhase.START, ProbePhase.ADD, ProbePhase.REPLACE),
    GLES_SURFACES("gles-surfaces", 2, ProbePhase.START, ProbePhase.ADD, ProbePhase.REPLACE),
    VULKAN_REPLACE("vulkan-replace", 1, ProbePhase.START, ProbePhase.REPLACE),
    GLES_REPLACE("gles-replace", 2, ProbePhase.START, ProbePhase.REPLACE),
    VULKAN_REINIT("vulkan-reinit", 1, ProbePhase.START, ProbePhase.RESTART),
    GLES_REINIT("gles-reinit", 2, ProbePhase.START, ProbePhase.RESTART),
    VULKAN_LOSS("vulkan-loss", 1, ProbePhase.LOSS),
    GLES_LOSS("gles-loss", 2, ProbePhase.LOSS);

    internal val phases = phases.toList()
    val windowCount = phases.count { it != ProbePhase.RESTART }

    companion object {
        fun parse(extra: String?, debuggable: Boolean, fresh: Boolean): ClearProbeAction? =
            if (debuggable && fresh) entries.firstOrNull { it.extra == extra } else null
    }
}

interface ClearProbeDriver<T : Any> {
    fun start(backend: Int, surface: T, width: Int, height: Int): Int
    fun add(surface: T, width: Int, height: Int): Int
    fun replace(surface: T, width: Int, height: Int): Int
    fun frame(): Int
    fun stop()
    fun loss()
}

class ClearProbeRun<T : Any>(
    private val action: ClearProbeAction,
    private val driver: ClearProbeDriver<T>,
    private val framesPerPhase: Int = 60,
) {
    private class Window<T>(val surface: T, val width: Int, val height: Int)

    private val windows = MutableList<Window<T>?>(action.windowCount) { null }
    private var phase = 0
    private var frames = 0
    private var running = false
    private var done = action == ClearProbeAction.INSPECT

    fun available(index: Int, surface: T, width: Int, height: Int) {
        if (done) return
        val old = windows[index]
        if (old?.surface === surface && old.width == width && old.height == height) return
        if (running) {
            cancel()
            return
        }
        windows[index] = if (width > 0 && height > 0) Window(surface, width, height) else null
    }

    fun tick(): Boolean {
        if (done) return false
        if (frames == 0) {
            if (windows.any { it == null }) return true
            if (!distinctSurfaces() || !beginPhase()) return cancel()
        }
        if (driver.frame() != 0) return cancel()
        if (++frames < framesPerPhase) return true
        frames = 0
        if (action.phases[phase] == ProbePhase.LOSS) driver.loss()
        phase++
        return if (phase < action.phases.size) true else cancel()
    }

    private fun distinctSurfaces() = windows.indices.all { i ->
        (0 until i).none { j -> windows[i]?.surface === windows[j]?.surface }
    }

    private fun beginPhase(): Boolean {
        val step = action.phases[phase]
        val index = if (step == ProbePhase.RESTART) 0 else phase
        val window = checkNotNull(windows[index])
        return with(window) {
            when (step) {
                ProbePhase.ADD -> driver.add(surface, width, height) == 0
                ProbePhase.REPLACE -> driver.replace(surface, width, height) == 0
                ProbePhase.START, ProbePhase.RESTART, ProbePhase.LOSS -> {
                    if (running) driver.stop()
                    running = driver.start(action.backend, surface, width, height) == 0
                    running
                }
            }
        }
    }

    fun cancel(): Boolean {
        done = true
        if (running) driver.stop()
        running = false
        windows.clear()
        return false
    }
}
