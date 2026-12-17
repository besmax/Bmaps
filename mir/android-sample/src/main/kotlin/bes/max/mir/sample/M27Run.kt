/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.view.Surface
import bes.max.mir.recovery.RendererSurface
import bes.max.mir.recovery.RendererWork
import kotlin.math.abs
import kotlin.math.pow

internal data class M27Launch(val options: BackendOptions, val motion: Motion, val path: MotionPath)

internal fun m27Launch(choice: String?, motion: String?, debug: Boolean, path: String? = null): M27Launch? {
    val requested = MotionPath.entries.firstOrNull { it.name.equals(path, true) } ?: MotionPath.Live
    val selected = if (!debug && requested.scene != 0) MotionPath.Live else requested
    val backend = if (choice == null && selected.scene != 0) "auto" else choice
    val options = BackendOptions.parse(backend, debug, false) ?: return null
    val initial = Motion.entries.firstOrNull { it.name.equals(motion ?: "Pan", ignoreCase = true) } ?: return null
    return M27Launch(options, initial, selected)
}

private object M27Native {
    external fun frame(
        owner: Long, revision: Long, input: Long, width: Int, height: Int, x: Float, y: Float, scale: Double, degrees: Double,
        measure: Boolean, gpu: Boolean, base: Boolean, scene: Int, marker: FloatArray, frameId: LongArray,
    ): Int
    external fun present(owner: Long, id: Long): Long
}

internal class M27Run(
    host: AndroidRendererHost,
    private val options: BackendOptions,
    private val texture: Boolean,
    safe: () -> Unit,
    val path: MotionPath,
    private val log: (String) -> Unit,
) {
    constructor(host: AndroidRendererHost, options: BackendOptions, texture: Boolean,
                safe: () -> Unit, log: (String) -> Unit) : this(host, options, texture, safe, MotionPath.Live, log)

    private data class Tick(val revision: Long, val time: Long)
    private val queue = SubmissionQueue<Tick>(path)
    private var origin = 0L
    private var sent = 0L
    private var previousMotion: Motion? = null
    val hasDelayedFrame get() = work != null && lastInput != 0L && sent != revision
    private val driver = SurfaceDriver(host, safe, log)
    private val policy = host.recovery
    private val recovery = policy?.let(::RendererSurface)
    private val marker = FloatArray(2)
    private val frameId = LongArray(2)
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

    private data class Pending(
        val id: Long, val input: Long, val generation: Long, val revision: Long,
        val work: RendererWork, var polls: Int = 0,
    )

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

    fun draw(motion: Motion, start: Long, input: Long, flush: Boolean = false): ProbeFrame? {
        val current = work ?: return null
        if (input <= lastInput || start !in 0..input || !current.isCurrent()) return null
        val reset = flush || lastInput == 0L || origin != start || motion != previousMotion
        val tick = queue.submit(Tick(++revision, input), reset)
        previousMotion = motion
        origin = start
        lastInput = input
        val now = tick.time
        if (sent == tick.revision) return reference(motion, start, input, width, height)
        val target = reference(motion, start, now, width, height)
        val seconds = (now - start) / 1e9
        val scale = if (motion == Motion.Zoom || motion == Motion.Combined) {
            2.0.pow(1.0 - abs((seconds * 2 + 1) % 4 - 2))
        } else 1.0
        val degrees = if (motion == Motion.Rotation || motion == Motion.Combined) seconds * 90 else 0.0
        val status = driver.render(owner) {
            M27Native.frame(
                owner, tick.revision, now, width, height, target.x, target.y, scale, degrees,
                !texture, path == MotionPath.Gpu, path == MotionPath.Base, path.scene, marker, frameId,
            )
        }
        val submitted = System.nanoTime()
        if (status != 0) {
            fail("frame", status)
            return null
        }
        sent = tick.revision
        val id = frameId[0]
        val generation = frameId[1]
        val backend = policy?.active?.backend
        if (id >= 0) {
            if (pending.size == 32) pending.removeFirst()
            pending.addLast(Pending(id, now, generation, tick.revision, current))
        }
        log("owner=$owner generation=$generation backend=$backend motion=$motion revision=${tick.revision} inputNs=$now submitReturnNs=$submitted x=${marker[0]} y=${marker[1]} " +
            if (id >= 0) "eglId=$id" else "presentation=unsupported")
        if (tick.time != input) return reference(motion, start, input, width, height)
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
                log("owner=$owner generation=${sample.generation} confirmedRevision=${sample.revision} eglId=${sample.id} inputNs=${sample.input} presentNs=$time " +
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
