/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

import bes.max.mir.sample.IosRendererRecovery
import platform.posix.*

private fun writeFile(path: String, text: String) {
    val file = checkNotNull(fopen(path, "wb"))
    check(fputs(text, file) >= 0)
    check(fclose(file) == 0)
}

fun main(args: Array<String>) {
    val root = args.single()
    fun launch(vararg flags: String) = IosRendererRecovery(root, flags.toList())
    fun freshToken() = checkNotNull(launch().beginAttempt())

    check(launch("m26-safe-extra").allowed)
    check(!launch("m26-safe", "m26-reset").allowed)
    check(launch("m24").beginAttempt() == null)
    check(!launch("m25").allowed)
    val reset = launch("m26-reset")
    check(reset.allowed && launch().allowed)

    val one = launch()
    val first = checkNotNull(one.beginAttempt())
    check(first.startsWith("mir26:") && first.endsWith(":Metal") && first.all { it.code in 33..126 })
    check(one.beginAttempt() == null)
    one.finishAttempt(false)
    val second = checkNotNull(one.beginAttempt())
    check(second != first)
    check(one.presented())
    one.finishAttempt(false)
    writeFile(one.fatalPath, second)
    check(launch().allowed)

    val abandoned = freshToken()
    val next = launch()
    check(next.allowed && next.beginAttempt() != abandoned)
    writeFile(next.fatalPath, abandoned)
    check(launch().allowed)
    val failed = launch()
    check(failed.beginAttempt() != null)
    failed.finishAttempt(true)
    check(failed.beginAttempt() == null)
    val runtime = launch()
    check(runtime.beginAttempt() != null && runtime.presented())
    runtime.finishAttempt(true)
    check(runtime.beginAttempt() == null && launch().allowed)

    val active = launch()
    val token = checkNotNull(active.beginAttempt())
    check(active.fatalPath.startsWith("$root/"))
    check(active.presented() && active.presented())
    writeFile(active.fatalPath, token)
    val pending = "$root/mir-renderer-state.new"
    check(mkdir(pending, 448u) == 0)
    check(!launch().allowed && access(active.fatalPath, F_OK) == 0)
    check(rmdir(pending) == 0)
    val consumed = launch("m26-reset")
    check(!consumed.allowed && consumed.fatalPresented == true)
    check(access(active.fatalPath, F_OK) != 0)
    val again = launch()
    check(!again.allowed && again.fatalPresented == null && again.beginAttempt() == null)

    val other = "$root/init"
    check(mkdir(other, 448u) == 0)
    fun restart() = IosRendererRecovery(other, emptyList())
    val init = restart()
    writeFile(init.fatalPath, checkNotNull(init.beginAttempt()) + "\n")
    val valid = restart()
    check(valid.allowed && valid.fatalPresented == null)
    writeFile(valid.fatalPath, checkNotNull(valid.beginAttempt()))
    val crashed = restart()
    check(!crashed.allowed && crashed.fatalPresented == false)
    writeFile("$other/mir-renderer-state", "broken")
    writeFile(valid.fatalPath, "preserve")
    check(!restart().allowed && access(valid.fatalPath, F_OK) == 0)
    check(!IosRendererRecovery("relative", emptyList()).allowed)
    println("iOS persistent choice, attempt lifecycle, fatal consumption and replay passed")
}
