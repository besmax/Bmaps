/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal class MetalProbe(
    private var onDrawableSizeChanged: ((Int, Int) -> Unit)? = null,
    private val currentFrame: (() -> ProbeFrame?)? = null,
    private var draw: ((MetalFrame) -> Boolean)?,
) {
    private var width = 0
    private var height = 0
    private var marker: ProbeFrame? = null
    private var transaction = true
    private var submitted: MetalFrame? = null

    fun update(alternate: Boolean, frame: ProbeFrame?) {
        if (draw == null) return
        marker = frame
        transaction = !alternate
        submitIfNeeded()
    }

    fun layout(widthPoints: Double, heightPoints: Double, scale: Double, active: Boolean) {
        if (draw == null) return
        val widthPixels = if (active) (widthPoints * scale).roundToInt() else 0
        val heightPixels = if (active) (heightPoints * scale).roundToInt() else 0
        if (widthPixels > 0 && heightPixels > 0) {
            setDrawableSize(widthPixels, heightPixels)
        } else {
            setDrawableSize(0, 0)
        }
        submitIfNeeded()
    }

    fun dispose() {
        draw = null
        marker = null
        setDrawableSize(0, 0)
        onDrawableSizeChanged = null
    }

    private fun setDrawableSize(width: Int, height: Int) {
        if (this.width == width && this.height == height) return
        this.width = width
        this.height = height
        submitted = null
        onDrawableSizeChanged?.invoke(width, height)
    }

    private fun submitIfNeeded() {
        if (width == 0) return
        val projected = (if (currentFrame == null) marker else currentFrame.invoke()) ?: return
        val frame = MetalFrame(width, height, projected, transaction)
        if (frame != submitted && draw?.invoke(frame) == true) submitted = frame
    }
}

internal data class MetalFrame(
    val width: Int,
    val height: Int,
    val marker: ProbeFrame,
    val presentsWithTransaction: Boolean,
) {
    val background = 0xFF112233u.toInt()

    fun presentationLog(time: Double): String? {
        if (!time.isFinite() || time <= 0.0) return null
        val nanos = (time * 1_000_000_000).roundToLong()
        return "MirProbe presentsWithTransaction=$presentsWithTransaction " +
            "timestampNanos=${marker.timestampNanos} x=${marker.x} y=${marker.y} presentedTimeNanos=$nanos"
    }

    fun patch(): MetalPatch? {
        val x = floor(marker.x).toInt()
        val y = floor(marker.y).toInt()
        val left = maxOf(0, x - Radius)
        val top = maxOf(0, y - Radius)
        val right = minOf(width, x + Radius + 1)
        val bottom = minOf(height, y + Radius + 1)
        if (left >= right || top >= bottom) return null

        val patch = MetalPatch(left, top, right - left, bottom - top)
        for (row in 0 until patch.height) {
            val dy = top + row + 0.5 - marker.y
            for (column in 0 until patch.width) {
                val dx = left + column + 0.5 - marker.x
                patch.pixels[row * patch.stride + column] =
                    if (dx * dx + dy * dy <= Radius * Radius) Cyan else background
            }
        }
        return patch
    }
}

internal class MetalPatch(val left: Int, val top: Int, val width: Int, val height: Int) {
    // Little-endian ARGB words supply BGRA8 texels with a 256-byte row pitch.
    val stride = 256 / Int.SIZE_BYTES
    val pixels = IntArray(stride * height)
}

private const val Radius = 10
private val Cyan = 0xFF00FFFFu.toInt()
