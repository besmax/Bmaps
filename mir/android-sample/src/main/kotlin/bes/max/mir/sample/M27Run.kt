/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.view.Surface
import kotlin.math.abs
import kotlin.math.pow

internal data class M27Launch(val options: BackendOptions, val motion: Motion)

internal fun m27Launch(choice: String?, motion: String?, debug: Boolean): M27Launch? {
    val options = BackendOptions.parse(choice, debug, false) ?: return null
    val initial = Motion.entries.firstOrNull { it.name.equals(motion ?: "Pan", ignoreCase = true) } ?: return null
    return M27Launch(options, initial)
}

private object M27Native {
    external fun frame(
        owner: Long, revision: Long, input: Long, width: Int, height: Int, x: Float, y: Float, scale: Double, degrees: Double,
        measure: Boolean, marker: FloatArray, frameId: LongArray,
    ): Int
    external fun present(owner: Long, id: Long): Long
}

internal class M27Run(
    host: AndroidRendererHost,
    private val options: BackendOptions,
    private val texture: Boolean,
    safe: () -> Unit,
    private val log: (String) -> Unit,
) {
    private val driver = SurfaceDriver(host, safe, log)
    private val recovery = host.recovery?.let(::RendererSurface)
    private val marker = FloatArray(2)
    private val frameId = LongArray(1)
    private var surface: Surface? = null
    private var owner = 0L
    private var width = 0
    private var height = 0
    private var closed = false
    var revision = 0L
        private set
    private var lastInput = 0L
    private var work: RendererWork? = null
    private val pending = ArrayDeque<Pending>()

    private data class Pending(val id: Long, val input: Long, val work: RendererWork, var polls: Int = 0)

    fun changed(next: Surface, w: Int, h: Int) {
        if (closed) return
        if (w <= 0 || h <= 0) return destroyed()
        if (next !== surface) {
            destroyed()
            if (closed) return
            surface = next
            owner = driver.start(next, w, h, options)
        } else {
            if (owner == 0L || width == w && height == h) return
            val code = driver.resize(owner, w, h)
            if (code != 0) return fail("resize", code)
        }
        if (owner == 0L) return
        pending.clear()
        work = checkNotNull(recovery).attach()
        width = w
        height = h
        lastInput = 0L
        log("owner=$owner surface=${if (texture) "TextureView" else "SurfaceView"} size=${w}x$h clock=monotonic")
    }

    fun draw(motion: Motion, start: Long, now: Long): ProbeFrame? {
        val current = work ?: return null
        if (now <= lastInput || start !in 0..now || !current.isCurrent()) return null
        val target = reference(motion, start, now, width, height)
        val seconds = (now - start) / 1e9
        val scale = if (motion == Motion.Zoom || motion == Motion.Combined) {
            2.0.pow(1.0 - abs((seconds * 2 + 1) % 4 - 2))
        } else 1.0
        val degrees = if (motion == Motion.Rotation || motion == Motion.Combined) seconds * 90 else 0.0
        val status = driver.render(owner) {
            M27Native.frame(
                owner, revision + 1, now, width, height, target.x, target.y, scale, degrees, !texture, marker, frameId,
            )
        }
        val submitted = System.nanoTime()
        if (status != 0) {
            fail("frame", status)
            return null
        }
        revision++
        lastInput = now
        val id = frameId[0]
        if (id >= 0) {
            if (pending.size == 32) pending.removeFirst()
            pending.addLast(Pending(id, now, current))
        }
        log("owner=$owner motion=$motion revision=$revision inputNs=$now submitReturnNs=$submitted x=${marker[0]} y=${marker[1]} " +
            if (id >= 0) "eglId=$id" else "presentation=external")
        return ProbeFrame(now, marker[0], marker[1])
    }

    fun poll() {
        repeat(pending.size) {
            val sample = pending.removeFirst()
            if (!sample.work.isCurrent()) return@repeat
            val time = M27Native.present(owner, sample.id)
            if (time == -2L && ++sample.polls < 32) {
                pending.addLast(sample)
            } else if (time in sample.input..System.nanoTime()) {
                if (!sample.work.presented()) {
                    close()
                    return
                }
                log("owner=$owner eglId=${sample.id} inputNs=${sample.input} presentNs=$time " +
                    "latencyNs=${time - sample.input} source=EGL_DISPLAY_PRESENT_TIME_ANDROID")
            }
        }
    }

    fun destroyed() {
        pending.clear()
        recovery?.detach()
        work = null
        surface = null
        if (owner == 0L) return
        val status = driver.stop(owner)
        owner = 0L
        if (status != 0) {
            closed = true
            driver.failure("stop", status)
        }
    }

    fun close() {
        closed = true
        destroyed()
    }

    private fun fail(stage: String, status: Int) {
        driver.failure(stage, status)
        destroyed()
    }
}
