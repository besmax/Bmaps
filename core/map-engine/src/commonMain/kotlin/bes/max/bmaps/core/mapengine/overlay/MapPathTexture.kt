/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.overlay

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.graphics.MAX_PATH_POINTS
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import androidx.compose.ui.geometry.Offset
import bes.max.mir.Camera
import bes.max.mir.SceneViewport
import bes.max.mir.StyledPath
import bes.max.mir.rasterize
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A map-anchored preview of a continuous path. Its stroke scales with the map. */
class MapPathTexture internal constructor(
    points: List<MapPoint>,
    internal val bounds: MapWindow,
    internal val image: MirPixels,
) {
    /** Reuse these immutable points in MapPath for constant-time geometry matching. */
    val points: List<MapPoint> = object : AbstractList<MapPoint>() {
        private val data = points.toTypedArray()
        override val size get() = data.size
        override fun get(index: Int) = data[index]
    }

    internal fun matches(path: MapPath) = !path.filled && (points === path.points || points == path.points)

    companion object {
        /** Render one run away from composition. Leave room for other overlays in the shared upload budget. */
        suspend fun prepare(path: StyledPath): MapPathTexture? = withContext(Dispatchers.Default) {
            val geometry = path.geometry
            if (geometry.runCount != 1 || geometry.vertexCount > MAX_PATH_POINTS) return@withContext null
            val points = List(geometry.vertexCount) { i -> MapPoint(geometry[i].x, geometry[i].y) }
            if (points.any { !it.isValid }) return@withContext null
            val left = points.minOf { it.x }
            val top = points.minOf { it.y }
            val dx = points.maxOf { it.x } - left
            val dy = points.maxOf { it.y } - top
            val margin = ceil(path.style.widthPx / 2) + 2
            val scale = (640 - 2 * margin) / maxOf(dx, dy)
            if (!scale.isFinite() || scale <= 0) return@withContext null
            val width = ceil(dx * scale + 2 * margin).toInt().coerceAtMost(640)
            val height = ceil(dy * scale + 2 * margin).toInt().coerceAtMost(640)
            val x = left + dx / 2
            val y = top + dy / 2
            val viewport = SceneViewport(Camera(x, y, scale, 0.0), width, height)
            val rx = width * .5 / scale
            val ry = height * .5 / scale
            if (x - rx >= x || x + rx <= x || y - ry >= y || y + ry <= y) return@withContext null
            val texture = path.rasterize(viewport, maxBytes = 640 * 640 * 4) ?: return@withContext null
            MapPathTexture(points, MapWindow(x - rx, y - ry, x + rx, y + ry), texture)
        }
    }
}

internal fun MirGraphicsQuad.hitPathTexture(pixel: Offset, tolerance: Float): Boolean {
    val ux = xy[2].toDouble() - xy[0]
    val uy = xy[3].toDouble() - xy[1]
    val vx = xy[6].toDouble() - xy[0]
    val vy = xy[7].toDouble() - xy[1]
    val det = ux * vy - uy * vx
    if (det == 0.0 || !pixel.x.isFinite() || !pixel.y.isFinite()) return false
    val dx = pixel.x.toDouble() - xy[0]
    val dy = pixel.y.toDouble() - xy[1]
    val x = (dx * vy - dy * vx) / det * image.width
    val y = (dy * ux - dx * uy) / det * image.height
    val sx = hypot(ux, uy) / image.width
    val sy = hypot(vx, vy) / image.height
    val radius = tolerance.toDouble().coerceAtLeast(0.0)
    if (!x.isFinite() || !y.isFinite()) return false
    if (!radius.isFinite() || sx == 0.0 || sy == 0.0) return false
    if (image.covered(x, y, opacity)) return true
    if (radius == 0.0) return false
    val nearestX = x.coerceIn(0.0, image.width.toDouble())
    val nearestY = y.coerceIn(0.0, image.height.toDouble())
    if (hypot((nearestX - x) * sx, (nearestY - y) * sy) > radius) return false
    if (image.covered(nearestX, nearestY, opacity)) return true
    val left = floor(x - radius / sx - .5).toInt().coerceAtLeast(0)
    val right = floor(x + radius / sx + .5).toInt().coerceAtMost(image.width - 1)
    val top = floor(y - radius / sy - .5).toInt().coerceAtLeast(0)
    val bottom = floor(y + radius / sy + .5).toInt().coerceAtMost(image.height - 1)
    for (row in top..bottom) for (col in left..right) {
        if ((image.rgba[(row * image.width + col) * 4 + 3].toInt() and 255) * opacity < .5f) continue
        val tx = (col + .5 - x) * sx
        val ty = (row + .5 - y) * sy
        val distance = hypot(tx, ty)
        if (distance <= radius) return true
        val alongX = x + tx.coerceIn(-radius, radius) / sx
        val alongY = y + ty.coerceIn(-radius, radius) / sy
        if (image.covered(alongX, y, opacity) || image.covered(x, alongY, opacity)) return true
        if (image.covered(x + tx / sx * (radius / distance), y + ty / sy * (radius / distance), opacity)) return true
    }
    return false
}

// The raster sampler clamps to texel centers and filters premultiplied RGBA linearly.
private fun MirPixels.covered(x: Double, y: Double, opacity: Float): Boolean {
    if (x !in 0.0..width.toDouble() || y !in 0.0..height.toDouble()) return false
    val u = (x - .5).coerceIn(0.0, width - 1.0)
    val v = (y - .5).coerceIn(0.0, height - 1.0)
    val col = u.toInt()
    val row = v.toInt()
    fun alpha(i: Int, j: Int) = rgba[(j * width + i) * 4 + 3].toInt() and 255
    fun horizontal(j: Int): Double {
        val a = alpha(col, j)
        val b = alpha(minOf(col + 1, width - 1), j)
        return a + (b - a) * (u - col)
    }
    val a = horizontal(row)
    val b = horizontal(minOf(row + 1, height - 1))
    return ((a + (b - a) * (v - row)) * opacity).roundToInt() > 0
}
