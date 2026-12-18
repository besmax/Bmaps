/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.util.Log
import android.view.Surface
import java.io.File

internal const val ProbeLog = "MirProbe"

internal class AndroidProbeDriver(private val directory: File) : ClearProbeDriver<Surface> {
    private var frames = 0

    fun inspect() {
        val init = File(directory, "mir-probe.init").length()
        val fatal = File(directory, "mir-probe.fatal").length()
        Log.i(ProbeLog, "initBytes=$init fatalBytes=$fatal")
    }

    override fun start(backend: Int, surface: Surface, width: Int, height: Int) =
        transition("start backend=$backend", width, height) {
            ProbeNative.start(directory.absolutePath, backend, surface, width, height)
        }

    override fun add(surface: Surface, width: Int, height: Int) =
        transition("add", width, height) { ProbeNative.add(surface, width, height) }

    override fun replace(surface: Surface, width: Int, height: Int) =
        transition("replace", width, height) { ProbeNative.replace(surface, width, height) }

    private inline fun transition(name: String, width: Int, height: Int, submit: () -> Int): Int {
        Log.i(ProbeLog, "$name ${width}x$height previousFrames=$frames")
        frames = 0
        val status = submit()
        Log.i(ProbeLog, "$name status=$status")
        inspect()
        return status
    }

    override fun frame(): Int {
        val status = ProbeNative.frame()
        if (status == 0) frames++
        if (frames == 1 || status != 0) {
            Log.i(ProbeLog, "frame status=$status frames=$frames")
            inspect()
        }
        return status
    }

    override fun stop() {
        Log.i(ProbeLog, "stop frames=$frames")
        ProbeNative.stop()
        frames = 0
        Log.i(ProbeLog, "stopped")
        inspect()
    }

    override fun loss() {
        inspect()
        Log.w(ProbeLog, "injecting device loss after $frames frames")
        ProbeNative.loss()
        Log.e(ProbeLog, "loss returned unexpectedly")
    }
}

private object ProbeNative {
    init { System.loadLibrary("mir") }

    external fun start(directory: String, backend: Int, surface: Surface, width: Int, height: Int): Int
    external fun add(surface: Surface, width: Int, height: Int): Int
    external fun replace(surface: Surface, width: Int, height: Int): Int
    external fun frame(): Int
    external fun stop()
    external fun loss()
}
