/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.overlay

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.hypot

private val star = floatArrayOf(
    0f, -33f, 9.5f, -11f, 33f, -9f, 15f, 7f, 20f, 30f,
    0f, 18f, -20f, 30f, -15f, 7f, -33f, -9f, -9.5f, -11f,
)
private val arrow = floatArrayOf(0f, -35f, 26f, 28f, 0f, 15f, -26f, 28f)
private val flag = floatArrayOf(-21f, -28f, 4f, -28f, 8f, -21f, 28f, -21f, 24f, 7f, 4f, 7f, 0f, 0f, -21f, 0f)

internal fun renderMarkerIcon(icon: MapMarkerIcon, color: Color): MapMarkerImage {
    val target = MarkerRaster(MARKER_SIDE)
    val fill = color.toArgb() or (255 shl 24)
    val opacity = color.alpha
    val isPin = icon == MapMarkerIcon.PIN
    fun edge(x: Float, y: Float) = if (isPin) pinDistance(x, y) else hypot(x, y - 64f) - 56f
    target.paint { px, py, i ->
        val x = px - 64f
        val y = py - 64f
        val distance = edge(x, py)
        if (distance > 0f && opacity > 0f) {
            target.shadow(i, edge(x, py - 2f), opacity)
        }
        if (distance < .5f) {
            val symbol = when (icon) {
                MapMarkerIcon.PIN -> hypot(x, py - 49f) - 15f
                MapMarkerIcon.STAR -> polygonDistance(x, y, star)
                MapMarkerIcon.ARROW -> polygonDistance(x, y, arrow)
                MapMarkerIcon.FLAG -> minOf(rounded(x + 21f, y, 3f, 31f, 3f), polygonDistance(x, y, flag))
                MapMarkerIcon.CAMERA -> cameraGlyph(x, y)
            }
            val white = maxOf(coverage(symbol), 1f - coverage(distance + 4f))
            val shade = (white * 255f).toInt()
            fun channel(shift: Int): Int {
                val value = fill ushr shift and 255
                return value + (255 - value) * shade / 255
            }
            val tint = (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
            target.over(i, tint, coverage(distance) * opacity)
        }
    }
    return target.finish()
}

private fun cameraGlyph(x: Float, y: Float): Float {
    val lens = hypot(x, y - 3f)
    val body = minOf(rounded(x, y - 3f, 31f, 22f, 6f), rounded(x, y + 20f, 14f, 7f, 4f))
    return minOf(maxOf(body, 15f - lens, 3f - hypot(x - 22f, y + 10f)), lens - 9f)
}

private fun polygonDistance(x: Float, y: Float, points: FloatArray): Float {
    var inside = false
    var best = Float.POSITIVE_INFINITY
    var a = points.size - 2
    for (b in points.indices step 2) {
        val dx = points[b] - points[a]
        val dy = points[b + 1] - points[a + 1]
        val u = x - points[a]
        val v = y - points[a + 1]
        val t = ((u * dx + v * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
        best = minOf(best, hypot(u - t * dx, v - t * dy))
        if ((points[a + 1] > y) != (points[b + 1] > y) && u < v * dx / dy) inside = !inside
        a = b
    }
    return if (inside) -best else best
}

private val digitSegments = intArrayOf(0x3f, 0x06, 0x5b, 0x4f, 0x66, 0x6d, 0x7d, 0x07, 0x7f, 0x6f)

internal fun MarkerRaster.badge(count: Int) {
    val label = if (count > 99) "99+" else count.toString()
    val half = 22f + (label.length - 1) * 8f
    val center = size - half - 6f
    paint { px, py, i ->
        val x = px - center
        val y = py - 28f
        val distance = rounded(x, y, half, 22f, 22f)
        if (distance in 0f..7f) shadow(i, distance)
        if (distance < .5f) {
            over(i, -1, coverage(distance))
            over(i, 0xff143552.toInt(), coverage(distance + 3f))
            for ((n, ch) in label.withIndex()) {
                val dx = x - (n - (label.length - 1) * .5f) * 16f
                if (abs(dx) < 8f) over(i, -1, coverage(digitDistance(ch, dx, y)))
            }
        }
    }
}

private fun digitDistance(ch: Char, x: Float, y: Float): Float {
    fun bar(x: Float, y: Float) = hypot(maxOf(abs(x) - 4.5f, 0f), y) - 1.8f
    if (ch == '+') return minOf(bar(x, y), bar(y, x))
    val bits = digitSegments[ch - '0']
    var best = Float.POSITIVE_INFINITY
    if (bits and 1 != 0) best = minOf(best, bar(x, y + 9f))
    if (bits and 2 != 0) best = minOf(best, bar(y + 4.5f, x - 4.5f))
    if (bits and 4 != 0) best = minOf(best, bar(y - 4.5f, x - 4.5f))
    if (bits and 8 != 0) best = minOf(best, bar(x, y - 9f))
    if (bits and 16 != 0) best = minOf(best, bar(y - 4.5f, x + 4.5f))
    if (bits and 32 != 0) best = minOf(best, bar(y + 4.5f, x + 4.5f))
    if (bits and 64 != 0) best = minOf(best, bar(x, y))
    return best
}
