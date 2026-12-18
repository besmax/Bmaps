/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

internal data class BackendOptions(val mode: Int, val injectFailure: Boolean) {
    companion object {
        fun parse(choice: String?, debug: Boolean, inject: Boolean): BackendOptions? {
            val mode = when (choice) {
                "auto" -> 0
                "vulkan" -> 1
                "gles" -> 2
                else -> return null
            }
            return BackendOptions(if (debug) mode else 0, debug && inject)
        }
    }
}

internal class BackendSurfaceController<S>(
    private val start: (S, Int, Int) -> Long,
    private val resize: (Long, Int, Int) -> Int,
    private val frame: (Long) -> Int,
    private val stop: (Long) -> Unit,
    private val failure: (String, Int) -> Unit,
) {
    private var surface: S? = null
    private var width = 0
    private var height = 0
    private var owner = 0L

    fun changed(next: S, w: Int, h: Int) {
        if (w <= 0 || h <= 0) {
            destroyed()
            return
        }
        if (surface !== next) {
            destroyed()
            surface = next
            owner = start(next, w, h)
        } else if (owner != 0L && (width != w || height != h)) {
            handle("resize", resize(owner, w, h))
        }
        width = w
        height = h
    }

    fun draw(): Boolean = owner != 0L && handle("frame", frame(owner))

    fun destroyed() {
        release()
        surface = null
    }

    private fun handle(stage: String, status: Int): Boolean {
        if (status == 0) return true
        failure(stage, status)
        release()
        return false
    }

    private fun release() {
        if (owner != 0L) stop(owner)
        owner = 0L
    }
}
