/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.view.Surface
import bes.max.mir.recovery.RendererBackend
import bes.max.mir.recovery.RendererCrash
import bes.max.mir.recovery.RendererEvidence
import bes.max.mir.recovery.RendererLaunch
import bes.max.mir.recovery.RendererPlatform
import bes.max.mir.recovery.RendererRecovery
import bes.max.mir.recovery.RendererStop
import bes.max.mir.recovery.RendererStore
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.sqrt

private object Fixture {
    init { System.loadLibrary("mir") }
    external fun nativeTime(): Long
    external fun state(mode: Int = 0, time: Long = -2): DoubleArray
}

private class Store : RendererStore {
    var saved = ""
    var rejectWrites = false
    var selections = 0
    var safe = false
        set(value) {
            if (value) selections++
            field = value
        }
    val host = AndroidRendererHost.open(Files.createTempDirectory("m27").toFile()) {
        RendererRecovery(this, RendererPlatform.Android29, RendererLaunch("run", 9, "test", 1), it, emptyList())
    }
    val policy get() = checkNotNull(host.recovery)
    val presented get() = saved.lines().last() == "true"
    val logs = mutableListOf<String>()
    override fun read(): String? = null
    override fun write(state: String): Boolean {
        if (rejectWrites) return false
        saved = state
        return true
    }
    override fun publishAttempt(token: String) = error("API 29")
    fun run(mode: Int = 0, texture: Boolean = false) =
        M27Run(host, BackendOptions(mode, false), texture, { safe = true }, logs::add)
}

private fun motion() = with(Store()) {
    val run = run()
    val surface = Surface()
    check(run.draw(Motion.Pan, 1, 2) == null)
    run.changed(surface, 721, 511)
    check(policy.active?.backend == RendererBackend.Vulkan)
    var start = 1_000_000_000L
    for (motion in Motion.entries) {
        for (elapsed in listOf(0L, 125_000_000L, 250_000_000L, 500_000_000L, 1_250_000_000L, 6_999_000_000L)) {
            val now = start + elapsed
            val overlay = checkNotNull(run.draw(motion, start, now))
            val gpu = Fixture.state()
            check(gpu[13].toLong() == run.revision && gpu[14] == 1.0 && run.revision > 0)
            check(gpu[0] == now.toDouble()) { "GPU camera timestamp ${gpu[0]} expected $now" }
            check(overlay == reference(motion, start, now, 721, 511))
            check(gpu[1].toFloat() == overlay.x && gpu[2].toFloat() == overlay.y && gpu[3] == 10.0)
            check(abs(gpu[6] + 360.5 - overlay.x) < 0.0001 && abs(gpu[7] + 255.5 - overlay.y) < 0.0001)
            check(gpu[8] == 721.0 && gpu[9] == 511.0)
            if (elapsed == 250_000_000L) {
                val zoom = motion == Motion.Zoom || motion == Motion.Combined
                val rotate = motion == Motion.Rotation || motion == Motion.Combined
                check(abs(gpu[4] - if (zoom) sqrt(2.0) else 1.0) < 1e-8)
                check(gpu[5] == if (rotate) 22.5 else 0.0)
            }
        }
        start += 8_000_000_000L
    }
    val before = Fixture.state()
    check(run.draw(Motion.Pan, 0, 100) == null && Fixture.state()[12] == before[12])
    run.changed(surface, 120, 87)
    check(run.draw(Motion.Zoom, start, start) == reference(Motion.Zoom, start, start, 120, 87))
    check(Fixture.state()[10] > before[10])
    val unsupported = logs.filter { "backend=Vulkan" in it && "presentation=unsupported" in it }
    check(unsupported.any { "generation=${before[10].toLong()} " in it })
    check(unsupported.last().contains("generation=${Fixture.state()[10].toLong()} "))
    check(!presented)
    run.destroyed()
    check(policy.active == null && run.draw(Motion.Pan, start, start + 1) == null)
    run.changed(Surface(), 100, 100)
    check(run.draw(Motion.Pan, start, start + 2) != null)
    run.close()
    run.changed(surface, 100, 100)
    check(policy.active == null)
}

private fun timing() = with(Store()) {
    val run = run()
    Fixture.state(1)
    val surface = Surface()
    run.changed(surface, 100, 100)
    check(policy.active?.backend == RendererBackend.Gles)
    Fixture.state()
    check(run.draw(Motion.Pan, 1000, 1200) != null)
    run.poll()
    check(!presented)
    Fixture.state(time = 1300)
    run.poll()
    run.poll()
    check(presented)
    val generation = Fixture.state()[10].toLong()
    check(logs.single { "revision=1 " in it }.contains("generation=$generation backend=Gles "))
    check(logs.single { "presentNs=" in it }.contains("generation=$generation confirmedRevision=1 "))
    check(logs.count { "inputNs=1200" in it && "presentNs=1300" in it && "latencyNs=100" in it &&
        "EGL_DISPLAY_PRESENT_TIME_ANDROID" in it } == 1) { logs }
    run.close()
}

private fun missing() {
    for (case in listOf("invalid", "early", "resize", "loss", "texture", "multiple", "unsupported")) with(Store()) {
        val run = run(2, case == "texture")
        Fixture.state(when (case) { "multiple" -> 3; "unsupported" -> 4; else -> 0 })
        val surface = Surface()
        run.changed(surface, 100, 100)
        check(run.draw(Motion.Pan, 1000, 1200) != null)
        if (case in listOf("texture", "multiple", "unsupported")) {
            check(logs.any { "backend=Gles" in it && "presentation=unsupported" in it })
        }
        if (case == "resize") run.changed(surface, 75, 90)
        if (case == "loss") {
            run.destroyed()
            run.changed(surface, 100, 100)
        }
        Fixture.state(time = when (case) { "invalid" -> -1; "early" -> 900; else -> 1500 })
        run.poll()
        check(!presented && logs.none { "latencyNs=" in it }) { case }
        run.close()
    }
}

private fun recovery() = with(Store()) {
    val run = run()
    run.changed(Surface(), 100, 100)
    val starts = Fixture.state(2)[11]
    check(run.draw(Motion.Combined, 1, 2) == null)
    check(policy.active == null && Fixture.state()[11] == starts)
    run.close()
    check(policy.setManualSafe(true))
    val blocked = run()
    blocked.changed(Surface(), 100, 100)
    check(safe && policy.active == null && Fixture.state()[11] == starts)
    blocked.close()
}

private fun driverPresentation() = with(Store()) {
    val driver = SurfaceDriver(host, { safe = true }, logs::add)
    Fixture.state()
    val owner = driver.start(Surface(), 100, 100, BackendOptions(2, false))
    check(owner > 0 && driver.frame(owner) == 0 && !presented)
    check(driver.resize(owner, 100, 100) == 0)
    Fixture.state(time = Fixture.nativeTime())
    check(driver.frame(owner) == 0 && !presented)
    Fixture.state(time = Fixture.nativeTime())
    check(driver.frame(owner) == 0 && presented)
    check(BackendNative.presented(owner))
    val beforeResize = Fixture.nativeTime()
    check(driver.resize(owner, 96, 96) == 0)
    check(!BackendNative.presented(owner) && presented)
    Fixture.state()
    check(driver.frame(owner) == 0 && !BackendNative.presented(owner))
    Fixture.state(time = beforeResize)
    check(driver.frame(owner) == 0 && !BackendNative.presented(owner))
    Fixture.state(time = Fixture.nativeTime())
    check(driver.frame(owner) == 0 && BackendNative.presented(owner))
    val token = checkNotNull(policy.active).token
    val snapshot = saved
    val next = object : RendererStore by this {
        override fun read() = snapshot
    }
    val recovered = RendererRecovery(next, RendererPlatform.Android29,
        RendererLaunch("later", 17, "test", 2), token, emptyList())
    check(recovered.crash == RendererCrash(RendererBackend.Gles, true, RendererEvidence.Fatal))
    check(driver.stop(owner) == 0)
}

private fun motionFailures() {
    for (fault in listOf(2, 5, 6)) with(Store()) {
        Fixture.state()
        val probe = run()
        val surface = Surface()
        probe.changed(surface, 100, 100)
        Fixture.state(fault)
        check(probe.draw(Motion.Pan, 1, 2) == null)
        Fixture.state()
        when (fault) {
            2 -> check(selections == 1 && policy.begin() == RendererStop.Exhausted)
            5 -> {
                check(!safe && policy.active == null)
                probe.changed(surface, 110, 110)
                check(probe.draw(Motion.Pan, 2, 3) != null)
            }
            6 -> {
                check(policy.active != null && !safe)
                check(host.retryRuntimeStop() == RendererStop.Exhausted)
                check(policy.active == null && policy.begin() == RendererStop.Exhausted)
            }
        }
        probe.close()
    }
}

private fun presentationWriteFailure() {
    for (motion in listOf(true, false)) for (failStop in listOf(false, true)) with(Store()) {
        Fixture.state()
        val mode = if (failStop) 7 else 0
        if (motion) {
            val probe = run(2)
            probe.changed(Surface(), 100, 100)
            check(probe.draw(Motion.Pan, 1, 2) != null)
            rejectWrites = true
            Fixture.state(mode, 3)
            probe.poll()
            probe.close()
        } else {
            val driver = SurfaceDriver(host, { safe = true }, logs::add)
            val owner = driver.start(Surface(), 100, 100, BackendOptions(2, false))
            check(driver.frame(owner) == 0)
            rejectWrites = true
            Fixture.state(mode, Fixture.nativeTime())
            driver.frame(owner)
            driver.stop(owner)
        }
        check(!policy.storageReady && selections == 1 && logs.count { "StorageFailure" in it } == 1) { logs }
        Fixture.state()
        if (failStop) check(host.retryRuntimeStop() == RendererStop.StorageFailure)
        check(host.retryRuntimeStop() == null)
    }
}

private fun delayedPause() = with(Store()) {
    val probe = M27Run(host, BackendOptions(2, false), false, { safe = true }, MotionPath.Late, logs::add)
    val surface = Surface()
    Fixture.state()
    probe.changed(surface, 400, 400)
    check(probe.draw(Motion.Pan, 1, 2) != null)
    check(probe.draw(Motion.Zoom, 1, 3) != null)
    check(Fixture.state()[0] == 3.0)
    check(probe.draw(Motion.Zoom, 1, 4) != null)
    check(probe.hasDelayedFrame)
    val count = Fixture.state()[12]
    check(probe.draw(Motion.Zoom, 1, 4, flush = true) == null)
    check(probe.hasDelayedFrame)
    check(probe.draw(Motion.Zoom, 2, 5, flush = true) != null)
    check(!probe.hasDelayedFrame && Fixture.state()[12] == count + 1)
    Fixture.state(5)
    check(probe.draw(Motion.Pan, 2, 6) == null)
    Fixture.state()
    probe.changed(surface, 410, 410)
    check(probe.draw(Motion.Pan, 2, 7) != null)
    check(Fixture.state()[0] == 7.0 && !probe.hasDelayedFrame)
    probe.close()
}

private fun paths() {
    for (mode in MotionPath.entries) with(Store()) {
        val probe = M27Run(host, BackendOptions(2, false), false, { safe = true }, mode, logs::add)
        val surface = Surface()
        Fixture.state()
        probe.changed(surface, 400, 400)
        val start = 10L
        val now = start + 20_000_000L
        check(probe.draw(Motion.Pan, start, start) == reference(Motion.Pan, start, start, 400, 400))
        check(probe.draw(Motion.Pan, start, now) == reference(Motion.Pan, start, now, 400, 400))
        val gpu = Fixture.state()
        check(gpu[17] == when (mode.name) { "Raster" -> 1.0; "Clips" -> 2.0; "Polygon" -> 6.0; "Track" -> 5.0; "Unique" -> 4.0; "Shared" -> 3.0; else -> 0.0 })
        check(gpu[16] == if (mode == MotionPath.Base) 1.0 else 0.0)
        check(gpu[15] == if (mode == MotionPath.Gpu) 1.0 else 0.0)
        check(gpu[13].toLong() == probe.revision - if (mode == MotionPath.Late) 1 else 0)
        check(gpu[0].toLong() == if (mode == MotionPath.Late) start else now)
        if (mode == MotionPath.Late) {
            val next = now + 20_000_000L
            check(probe.draw(Motion.Pan, start, next) == reference(Motion.Pan, start, next, 400, 400))
            val delayed = Fixture.state()
            check(delayed[12] == gpu[12] + 1)
            check(delayed[13].toLong() == probe.revision - 1)
            check(delayed[0].toLong() == now)
        }
        probe.changed(surface, 410, 410)
        check(probe.draw(Motion.Pan, start, now + 1) != null)
        check(Fixture.state()[0].toLong() == now + 1)
        probe.close()
    }
}

fun main() {
    check(m27Launch(null, null, true, "polygon")?.path?.name == "Polygon")
    check(m27Launch(null, null, false, "polygon") == null)
    check(m27Launch(null, null, true, "track")?.path?.name == "Track")
    check(m27Launch(null, null, false, "track") == null)
    check(m27Launch(null, null, true, "unique")?.path?.name == "Unique")
    check(m27Launch(null, null, false, "unique") == null)
    check(m27Launch(null, null, true, "shared")?.path?.name == "Shared")
    check(m27Launch(null, null, false, "shared") == null)
    check(m27Launch(null, null, true, "clips")?.path?.name == "Clips")
    check(m27Launch(null, null, false, "clips") == null)
    check(m27Launch(null, null, true, "raster")?.path?.name == "Raster")
    check(m27Launch("gles", "Combined", true, "raster")?.path?.name == "Raster")
    check(m27Launch(null, null, false, "raster") == null)
    check(m27Launch("auto", "Pan", false, "raster")?.path == MotionPath.Live)
    check(m27Launch("gles", "Pan", true, "base")?.path == MotionPath.Base)
    delayedPause()
    paths()
    motionFailures()
    presentationWriteFailure()
    driverPresentation()
    motion()
    check(m27Launch(null, "Pan", true) == null)
    check(m27Launch("auto", null, false)?.motion == Motion.Pan)
    check(m27Launch("gles", "Combined", true)?.options?.mode == 2)
    check(m27Launch("gles", "Rotation", false)?.options?.mode == 0)
    check(m27Launch("auto", "zoom", true)?.motion == Motion.Zoom)
    check(m27Launch("auto", "bad", true) == null)
    timing()
    missing()
    recovery()
    println("M27 Android host checks passed")
}
