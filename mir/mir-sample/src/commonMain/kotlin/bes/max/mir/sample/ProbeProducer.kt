/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

internal fun interface ProbeTarget {
    fun post(frame: ProbeFrame, background: Int, fill: Int, radius: Float): Boolean
}

internal class ProbeProducer(
    private val currentFrame: (() -> ProbeFrame?)? = null,
    private val target: ProbeTarget,
) {
    private var latest: ProbeFrame? = null
    private var visible = false
    private var available = false
    private var width = 0
    private var height = 0
    private var dirty = false
    private var disposed = false

    fun submit(frame: ProbeFrame) {
        if (disposed) return
        if (latest != frame) {
            latest = frame
            dirty = true
        }
        drawIfReady()
    }

    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        dirty = true
        drawIfReady()
    }

    fun surfaceAvailable(width: Int, height: Int) {
        available = true
        dirty = true
        surfaceChanged(width, height)
    }

    fun surfaceChanged(width: Int, height: Int) {
        if (!available) return
        if (this.width != width || this.height != height) {
            this.width = width
            this.height = height
            dirty = true
        }
        drawIfReady()
    }

    fun surfaceDestroyed() {
        available = false
    }

    fun dispose() {
        disposed = true
        latest = null
    }

    private fun drawIfReady() {
        val frame = (if (currentFrame == null) latest else currentFrame.invoke()) ?: return
        if (!dirty || !visible || !available || width <= 0 || height <= 0) return
        dirty = !target.post(frame, 0xFF112233.toInt(), 0xFF00FFFF.toInt(), 10f)
        if (!dirty) latest = frame
    }
}
