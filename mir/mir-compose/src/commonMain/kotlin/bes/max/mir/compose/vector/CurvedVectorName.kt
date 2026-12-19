/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.vector

import androidx.compose.ui.geometry.Offset
import bes.max.mir.graphics.TextureImage
import bes.max.mir.graphics.TexturedQuad
import kotlin.math.abs
import kotlin.math.atan2

/** Complete screen placement of one shaped line label. */
class VectorNamePlacement internal constructor(
    /** Screen position of the baseline path at half the run width. */
    val center: Offset,
    /** Contiguous texture strips in reading orientation. Submit or reject these together. */
    val draws: List<TexturedQuad>,
)

/**
 * Fit a whole [vectorNameTexture] to a connected [path] of at most 2048 screen points.
 * [preferred] reprojects an earlier anchor onto nearby geometry. Leave four pixels at each end.
 * Return null for invalid input, insufficient length, a turn over 25 degrees or more than 50
 * degrees of accumulated bending under the run. Texture orientation is independent of path order.
 */
fun curvedVectorName(
    image: TextureImage,
    path: List<Offset>,
    preferred: Offset? = null,
    opacity: Float = 1f,
): VectorNamePlacement? {
    if (path.size !in 2..2048 || image.width !in 1..512 || image.height !in 1..512 ||
        opacity !in 0f..1f || path.any { !it.x.isFinite() || !it.y.isFinite() }) return null
    val points = ArrayList<Offset>(path.size)
    for (point in path) {
        if (points.isEmpty() || (points.last() - point).getDistanceSquared() > .0001f) points.add(point)
    }
    if (points.size < 2) return null
    val first = points.first()
    val last = points.last()
    if (first.x > last.x || (first.x == last.x && first.y > last.y)) points.reverse()
    val line = LabelLine(points)
    val half = image.width / 2f
    if (!line.length.isFinite() || line.length < image.width + 8f) return null
    val middle = line.nearest(preferred).coerceIn(half + 4f, line.length - half - 4f)
    val start = middle - half
    val end = middle + half
    if (!(start < middle && middle < end && end <= line.length)) return null
    val bend = line.bend(start, end)
    if (bend > .873f) return null
    val axis = line.at(end) - line.at(start)
    val reverse = if (abs(axis.x) < axis.getDistance() * .001f) axis.y > 0 else axis.x < 0
    val count = if (bend < .001f) 1 else ((image.width + 11) / 12).coerceIn(2, 32)
    val centers = List(count+1) { i ->
        val fraction = (if (reverse) count-i else i).toDouble() / count
        line.at((start + image.width * fraction).toFloat())
    }
    val normals = centers.indices.map { i ->
        val tangent = centers[minOf(i+1, count)] - centers[maxOf(i-1, 0)]
        Offset(-tangent.y, tangent.x) * (image.height / (2f * tangent.getDistance()))
    }
    val draws = ArrayList<TexturedQuad>(count)
    for (i in 0 until count) {
        val a = centers[i] - normals[i]
        val b = centers[i+1] - normals[i+1]
        val c = centers[i+1] + normals[i+1]
        val d = centers[i] + normals[i]
        val step = centers[i+1] - centers[i]
        // A tight radius can fold the inside edge even if every turn is gentle.
        if (!((b-a).dot(step) > 0 && (c-d).dot(step) > 0)) return null
        val u = i.toFloat() / count
        val v = (i+1).toFloat() / count
        val uv = if (count == 1) null else floatArrayOf(u,0f, v,0f, v,1f, u,1f)
        draws.add(TexturedQuad(image, floatArrayOf(a.x,a.y, b.x,b.y, c.x,c.y, d.x,d.y), opacity, uv))
    }
    return VectorNamePlacement(line.at(middle), draws)
}

private fun Offset.dot(other: Offset): Float = x * other.x + y * other.y

private class LabelLine(private val points: List<Offset>) {
    private val distances = FloatArray(points.size).apply {
        for (i in 1 until size) this[i] = this[i-1] + (points[i] - points[i-1]).getDistance()
    }
    val length = distances.last()

    fun at(distance: Float): Offset {
        if (distance <= 0f) return points.first()
        if (distance >= length) return points.last()
        val index = distances.asList().binarySearch(distance)
        if (index >= 0) return points[index]
        val i = -index-1
        val fraction = (distance-distances[i-1]) / (distances[i]-distances[i-1])
        return points[i-1] + (points[i]-points[i-1]) * fraction
    }

    fun nearest(anchor: Offset?): Float {
        if (anchor == null) return length / 2
        var distance = length / 2
        var best = 16f
        for (i in 1 until points.size) {
            val p = points[i-1]
            val step = points[i]-p
            val t = ((anchor-p).dot(step) / step.getDistanceSquared()).coerceIn(0f, 1f)
            val error = (anchor - (p + step*t)).getDistanceSquared()
            if (error <= best) {
                best = error
                distance = distances[i-1] + t * (distances[i]-distances[i-1])
            }
        }
        return distance
    }

    fun bend(start: Float, end: Float): Float {
        var sum = 0f
        for (i in 1 until points.lastIndex) {
            if (distances[i] <= start || distances[i] >= end) continue
            val a = points[i]-points[i-1]
            val b = points[i+1]-points[i]
            val angle = abs(atan2(a.x*b.y - a.y*b.x, a.dot(b)))
            if (angle > .43634f) return Float.POSITIVE_INFINITY
            sum += angle
        }
        return sum
    }
}
