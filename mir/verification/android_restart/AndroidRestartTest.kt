/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.view.Surface
import bes.max.mir.recovery.RendererAttempt
import bes.max.mir.recovery.RendererBackend
import bes.max.mir.recovery.RendererCrash
import bes.max.mir.recovery.RendererEvidence
import bes.max.mir.recovery.RendererLaunch
import bes.max.mir.recovery.RendererPlatform
import bes.max.mir.recovery.RendererRecovery
import bes.max.mir.recovery.RendererRecoveryState
import bes.max.mir.recovery.RendererStop
import bes.max.mir.recovery.RendererStore
import bes.max.mir.recovery.RendererSurface
import java.io.File
import java.nio.file.Files

private object Faults {
    init { System.loadLibrary("mir") }
    external fun events(nextFault: Int): String
}

private fun expect(vararg expected: String, nextFault: Int = 0) {
    val events = Faults.events(nextFault).lines().filter(String::isNotEmpty)
    check(events == expected.toList()) { "expected=${expected.toList()} actual=$events" }
}

private class Launches : RendererStore {
    private val directory = Files.createTempDirectory("restart").toFile()
    val file = File(directory, "mir-bgfx-fatal")
    private var state: String? = null
    var writable = true
    private var launch = 0
    lateinit var policy: RendererRecovery
    val notices = mutableListOf<String>()
    var safe = false

    override fun read() = state
    override fun write(state: String): Boolean {
        if (writable) this.state = state
        return writable
    }
    override fun publishAttempt(token: String) = error("API 29")

    fun open(): AndroidRendererHost {
        launch++
        return AndroidRendererHost.open(directory) { token ->
            policy = RendererRecovery(
                this, RendererPlatform.Android29, RendererLaunch("run$launch", 9, "sample", launch.toLong()),
                token, emptyList(),
            )
            policy
        }
    }

    fun driver(host: AndroidRendererHost) = SurfaceDriver(host, { safe = true }, notices::add)
    fun arm(number: Int, backend: String) = "arm $file mir26:run$launch:$number:$backend"
}

private fun SurfaceDriver.startSingle(mode: Int = 0, inject: Boolean = false) =
    start(Surface(), 100, 100, BackendOptions(mode, inject))

private fun manualSafe() = with(Launches()) {
    check(!open().allowBgfx("safe", fresh = true))
    check(!open().allowBgfx(null, fresh = true))
    check(!open().allowBgfx("reset", fresh = false))
    check(!open().allowBgfx("unknown", fresh = true))
    val host = open()
    check(host.allowBgfx("reset", fresh = true))
    check(open().allowBgfx(null, fresh = true))
    writable = false
    check(!open().allowBgfx("safe", fresh = true))
    expect()
}

private fun restart() = with(Launches()) {
    open()
    file.writeText((policy.begin() as RendererAttempt).token, Charsets.US_ASCII)
    writable = false
    check(!open().allowBgfx(null, true) && file.exists())
    writable = true
    val host = open()
    check(!file.exists() && policy.crash == RendererCrash(RendererBackend.Vulkan, false, RendererEvidence.Fatal))
    val driver = driver(host)
    val owner = driver.startSingle()
    check(owner > 0)
    expect(arm(1, "Gles"), "gl", "one")
    check(driver.stop(owner) == 0)
    expect("stop")
    check(policy.active == null)
    file.writeText((policy.begin() as RendererAttempt).token)
    val next = open()
    check(policy.crashCount == 2 && !file.exists())
    check(driver(next).startSingle() == 0L && safe)
    check(open().allowBgfx("reset", true))
    check(policy.crash == null && policy.begin() == RendererStop.Safe)
    expect()
}

private fun badEvidence() {
    for (suffix in listOf("\n", "x".repeat(4096), "\u00ff")) with(Launches()) {
        open()
        file.writeText((policy.begin() as RendererAttempt).token + suffix)
        open()
        check(policy.crash == null && !file.exists())
    }
    with(Launches()) {
        check(file.mkdir())
        check(!open().allowBgfx(null, true))
    }
}

private fun standalone() = with(Launches()) {
    val host = open()
    val driver = driver(host)
    val owner = driver.startSingle(inject = true)
    check(owner > 0)
    expect("probe", arm(1, "Vulkan"), "vk", "one", "stop", arm(2, "Gles"), "gl", "one")
    check(driver(host).startSingle() == 0L)
    check(driver.stop(owner) == 0)
    val second = driver.startSingle()
    check(second != owner && second > 0)
    check(driver.stop(owner) != 0 && policy.active != null)
    expect("stop", arm(3, "Gles"), "gl", "one")
    val token = checkNotNull(policy.active).token
    check(driver.stop(second) == 0)
    expect("stop")
    file.writeText(token)
    open()
    check(policy.crash == null)
}

private fun faults() {
    with(Launches()) {
        expect(nextFault = 1)
        val driver = driver(open())
        val owner = driver.startSingle()
        check(owner > 0 && driver.stop(owner) == 0)
        expect("probe", arm(2, "Gles"), "gl", "one", "stop")
    }
    for (fault in 2..4) with(Launches()) {
        expect(nextFault = fault)
        val driver = driver(open())
        check(driver.startSingle() == 0L && policy.active == null)
        when (fault) {
            2 -> expect("probe", arm(1, "Vulkan"))
            3 -> {
                expect("probe", arm(1, "Vulkan"), "vk", arm(2, "Gles"), "gl")
                check(driver.startSingle() == 0L)
                expect()
            }
            4 -> expect("probe", arm(1, "Vulkan"), "vk")
        }
    }
    with(Launches()) {
        expect(nextFault = 3)
        check(driver(open()).startSingle(mode = 1) == 0L)
        expect("probe", arm(1, "Vulkan"), "vk")
    }
    with(Launches()) {
        writable = false
        check(driver(open()).startSingle() == 0L)
        expect()
    }
}

private fun dual() {
    for (fault in 6..7) with(Launches()) {
        val host = open()
        val maps = DualController(driver(host)) { _, _ -> }
        val first = Surface()
        maps.changed(0, first, 100, 100)
        expect("probe", arm(1, "Vulkan"), "vk", "one", nextFault = fault)
        maps.changed(1, Surface(), 100, 100)
        check(maps.draw() == (fault == 6))
        expect("probe", "add", "stop", arm(2, "Gles"), "gl", "one", "add",
            if (fault == 6) "two" else "stop")
        if (fault == 6) {
            maps.destroyed(0, first)
            check(maps.draw())
            expect("stop", arm(3, "Gles"), "gl", "one", "one")
        }
        maps.close()
        if (fault == 6) expect("stop") else check(driver(host).startSingle() == 0L)
        check(policy.active == null)
        expect()
    }
}

private fun runtimeFailure(dual: Boolean, resize: Boolean) = with(Launches()) {
    val host = open()
    val driver = driver(host)
    val owner = driver.startSingle()
    expect("probe", arm(1, "Vulkan"), "vk", "one")
    if (dual) {
        check(driver.add(owner, Surface(), 100, 100) == 0)
        expect("probe", "add")
    }
    expect(nextFault = if (resize) 21 else 20)
    val scene = longArrayOf(1, 0, 0, 0, 0, 0, 0)
    val result = when {
        resize && dual -> driver.resize(owner, true, 110, 110)
        resize -> driver.resize(owner, 110, 110)
        dual -> driver.frame(owner, scene, scene)
        else -> driver.frame(owner)
    }
    check(result != 0 && !safe && policy.active != null)
    if (!resize) expect(if (dual) "two" else "one")
    check(driver.stop(owner) == 0)
    expect("stop")
    check(safe && policy.active == null && marker() == null)
    check(driver(host).startSingle() == 0L && policy.begin() == RendererStop.Exhausted)
    expect()
}

private fun runtimeRejection() = with(Launches()) {
    val host = open()
    val driver = driver(host)
    for (fault in 22..24) {
        val owner = driver.startSingle()
        expect("probe", arm(fault - 21, "Vulkan"), "vk", "one", nextFault = fault)
        check(driver.resize(owner, false, 110, 110) != 0)
        check(driver.frame(owner) != 0)
        check(driver.stop(owner) == 0 && !safe && policy.active == null)
        expect("one", "stop")
    }
    val owner = driver.startSingle()
    check(owner > 0 && driver.stop(owner) == 0)
    expect("probe", arm(4, "Vulkan"), "vk", "one", "stop")
}

private fun runtimeOwnerMismatch() = with(Launches()) {
    val host = open()
    val driver = driver(host)
    val owner = driver.startSingle()
    val attempt = checkNotNull(policy.active)
    expect("probe", arm(1, "Vulkan"), "vk", "one", nextFault = 5)
    check(driver.stop(owner + 1) != 0)
    check(driver(host).stop(owner) != 0)
    check(policy.active === attempt && !safe)
    expect()
    check(driver.stop(owner) == 0)
    expect("stop")
}

private fun runtimeCleanup(terminal: Boolean) = with(Launches()) {
    val host = open()
    val first = driver(host)
    val owner = first.startSingle()
    val attempt = checkNotNull(policy.active)
    val persisted = read()
    expect("probe", arm(1, "Vulkan"), "vk", "one", nextFault = 21)
    if (terminal) check(first.resize(owner, false, 110, 110) != 0)
    expect(nextFault = 5)
    check(first.stop(owner) != 0)
    expect("stop", nextFault = 5)
    val replacement = driver(host)
    check(first.stop(owner) != 0 && first.frame(owner) != 0)
    check(replacement.startSingle() == 0L && !safe)
    expect(nextFault = 5)
    check(host.retryRuntimeStop() == RendererStop.Busy)
    check(policy.active === attempt && read() == persisted && !host.canLaunchProbe)
    expect("stop")
    check(replacement.startSingle() == 0L && !safe)
    expect()
    val outcome = host.retryRuntimeStop()
    expect("stop")
    check(policy.active == null && marker() == null)
    check(host.retryRuntimeStop() == null)
    if (terminal) {
        check(outcome == RendererStop.Exhausted && policy.effectiveSafe)
        check(replacement.startSingle() == 0L && safe)
        expect()
    } else {
        check(outcome == null && !policy.effectiveSafe)
        val next = replacement.startSingle()
        check(next > 0 && next != owner)
        check(first.stop(next) != 0 && replacement.stop(owner) != 0)
        check(replacement.stop(next) == 0 && !safe)
        expect("probe", arm(2, "Vulkan"), "vk", "one", "stop")
    }
}

private fun failedShutdown() = with(Launches()) {
    val host = open()
    val driver = driver(host)
    val owner = driver.startSingle(mode = 2)
    expect(arm(1, "Gles"), "gl", "one", nextFault = 5)
    check(driver.stop(owner) != 0)
    check(driver(host).startSingle() == 0L)
    expect("stop")
    file.writeText(checkNotNull(policy.active).token)
    open()
    check(policy.crash == RendererCrash(RendererBackend.Gles, false, RendererEvidence.Fatal))
}

private fun malformedScenes() {
    val native = Class.forName("bes.max.mir.sample.BackendNative")
    val start = native.declaredMethods.single { it.name == "start" }.apply { isAccessible = true }
    val instance = native.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
    for (scene in listOf(LongArray(6), LongArray(7), LongArray(7) { 20000 })) {
        val result = LongArray(2)
        val message = start.invoke(instance, 1, false, Surface(), 100, 100, scene, "/unused", "bad", result)
        check(message is String && message.contains("invalid scene") && result.all { it == 0L })
        expect()
    }
}

private fun Launches.marker() = checkNotNull(RendererRecoveryState.decode(checkNotNull(read()))).marker

private fun failedRollback() = with(Launches()) {
    val host = open()
    expect(nextFault = 5)
    check(driver(host).startSingle(inject = true) == 0L)
    val attempt = checkNotNull(policy.active)
    val persisted = read()
    check(marker()?.token == attempt.token && marker()?.presented == false)
    expect("probe", arm(1, "Vulkan"), "vk", "one", "stop", nextFault = 5)
    repeat(2) {
        check(driver(host).startSingle() == 0L)
        check(policy.active === attempt && read() == persisted && !safe)
        expect("stop", nextFault = if (it == 0) 5 else 0)
    }
    val replacement = driver(host)
    val owner = replacement.startSingle()
    check(owner > 0 && policy.active !== attempt)
    expect("stop", "probe", arm(2, "Vulkan"), "vk", "one")
    check(replacement.stop(owner) == 0 && policy.active == null && marker() == null)
    expect("stop")
}

private fun terminalStartup(fault: Int) = with(Launches()) {
    val host = open()
    expect(nextFault = fault)
    check(driver(host).startSingle() == 0L)
    if (fault == 2) expect("probe", arm(1, "Vulkan"))
    else expect("probe", arm(1, "Vulkan"), "vk")
    check(safe && policy.active == null && marker() == null && !host.canLaunchProbe)
    check(driver(host).startSingle() == 0L && policy.begin() == RendererStop.Exhausted)
    expect()
}

private fun contention() = with(Launches()) {
    val host = open()
    val first = driver(host)
    val owner = first.startSingle()
    val attempt = checkNotNull(policy.active)
    expect("probe", arm(1, "Vulkan"), "vk", "one")
    check(driver(host).startSingle() == 0L && policy.active === attempt && !safe)
    val other = Launches()
    val waiting = other.driver(other.open())
    check(waiting.startSingle() == 0L && other.policy.active == null && !other.safe)
    expect()
    check(first.stop(owner) == 0)
    val next = waiting.startSingle()
    check(next > 0 && waiting.stop(next) == 0)
    expect("stop", "probe", other.arm(2, "Vulkan"), "vk", "one", "stop")
}

private fun presentedSecondary(gles: Boolean) = with(Launches()) {
    val host = open()
    val maps = DualController(driver(host)) { _, _ -> }
    if (gles) expect(nextFault = 1)
    maps.changed(0, Surface(), 100, 100)
    check(maps.draw() && marker()?.presented == false)
    val surface = RendererSurface(policy)
    val stale = surface.attach()
    val current = surface.attach()
    check(!stale.presented() && current.presented())
    if (gles) expect("probe", arm(2, "Gles"), "gl", "one", "one", nextFault = 6)
    else expect("probe", arm(1, "Vulkan"), "vk", "one", "one", nextFault = 6)
    maps.changed(1, Surface(), 100, 100)
    if (gles) expect("add", "stop") else expect("probe", "add", "stop")
    check(!maps.draw() && !current.isCurrent() && policy.active == null && marker() == null)
    maps.close()
    expect()
}

private fun probeGate() = with(Launches()) {
    val manual = open()
    check(!manual.allowBgfx("safe", true) && !manual.canLaunchProbe)
    check(manual.allowBgfx("reset", true) && manual.canLaunchProbe)
    file.writeText((policy.begin() as RendererAttempt).token)
    val vulkanFailure = open()
    check(vulkanFailure.canLaunchProbe)
    val fallback = policy.begin() as RendererAttempt
    check(fallback.backend == RendererBackend.Gles)
    file.writeText(fallback.token)
    val glesFailure = open()
    check(glesFailure.allowBgfx("reset", true) && !glesFailure.canLaunchProbe)
    check(policy.begin() == RendererStop.Safe)
    expect()
}

private fun staleTerminalFailure() = with(Launches()) {
    open()
    val old = policy.begin() as RendererAttempt
    check(policy.cancel(old))
    val current = policy.begin() as RendererAttempt
    check(policy.exhaust(old) == RendererStop.Stale)
    check(policy.active === current && marker()?.token == current.token)
    check(policy.cancel(current) && policy.begin() is RendererAttempt)
}

private fun rollbackStorageFailure() = with(Launches()) {
    val host = open()
    expect(nextFault = 5)
    check(driver(host).startSingle(inject = true) == 0L)
    expect("probe", arm(1, "Vulkan"), "vk", "one", "stop")
    writable = false
    check(driver(host).startSingle() == 0L && safe && !policy.storageReady)
    expect("stop")
    check(driver(host).startSingle() == 0L && !host.canLaunchProbe)
    expect()
}

fun main() {
    probeGate()
    staleTerminalFailure()
    rollbackStorageFailure()
    failedRollback()
    terminalStartup(2)
    terminalStartup(4)
    contention()
    presentedSecondary(false)
    presentedSecondary(true)
    malformedScenes()
    standalone()
    manualSafe()
    restart()
    badEvidence()
    faults()
    dual()
    runtimeCleanup(terminal = false)
    runtimeCleanup(terminal = true)
    runtimeRejection()
    for (dual in listOf(false, true)) {
        runtimeFailure(dual, resize = false)
        runtimeFailure(dual, resize = true)
    }
    runtimeOwnerMismatch()
    failedShutdown()
    println("Android renderer restart host checks passed")
}
