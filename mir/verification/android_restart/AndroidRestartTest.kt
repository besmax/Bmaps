/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.view.Surface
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

fun main() {
    malformedScenes()
    standalone()
    manualSafe()
    restart()
    badEvidence()
    faults()
    dual()
    failedShutdown()
    println("Android renderer restart host checks passed")
}
