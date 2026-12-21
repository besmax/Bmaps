/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.roundToInt

// Samples straight ARGB and returns premultiplied ARGB with RGBA8 precision after each draw.
internal fun SceneFrame.referencePixel(sample: (SceneItem) -> Int): Int {
    val stack = ArrayDeque<Pair<Int, IsolationBoundary>>()
    var pixel = 0
    var boundary = 0
    for (index in 0..items.size) {
        while (boundary < isolation.size && isolation[boundary].index == index) {
            val event = isolation[boundary++]
            if (event.compositeOpacity != null) {
                stack.addLast(pixel to event)
                pixel = 0
            } else {
                val (background, start) = stack.removeLast()
                check(start.id == event.id)
                pixel = over(pixel, background, checkNotNull(start.compositeOpacity), straight = false)
            }
        }
        if (index < items.size) {
            val item = items[index]
            pixel = over(sample(item), pixel, item.opacity, straight = true)
        }
    }
    check(stack.isEmpty() && boundary == isolation.size)
    return pixel
}

private fun over(source: Int, destination: Int, opacity: Double, straight: Boolean): Int {
    val alpha = ((source ushr 24) * opacity).roundToInt()
    fun channel(shift: Int): Int {
        val component = source ushr shift and 255
        val src = when {
            shift == 24 -> alpha * 255
            straight -> component * alpha
            else -> (component * opacity).roundToInt() * 255
        }
        val dst = (destination ushr shift and 255) * (255 - alpha)
        return ((src + dst + 127) / 255) shl shift
    }
    return channel(24) or channel(16) or channel(8) or channel(0)
}
