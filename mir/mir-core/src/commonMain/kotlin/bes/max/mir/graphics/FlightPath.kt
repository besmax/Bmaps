/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint
import kotlin.math.*

/**
 * A route sample in caller coordinates.
 * @property point Horizontal position.
 * @property height Optional absolute elevation in caller units.
 */
data class FlightPoint(val point: ScenePoint, val height: Double? = null) {
    init { require(height == null || height.isFinite()) }
}

/**
 * Distance-indexed route shared by camera replay and elevated ribbons.
 * @param points Two to 4096 samples with distinct consecutive positions. Missing heights
 * interpolate by planar distance, extend the nearest endpoint or use zero for an absent profile.
 */
class FlightPath(points: List<FlightPoint>) {
    internal val profile: List<FlightPoint>
    private val distance: DoubleArray

    init {
        require(points.size in 2..4096)
        distance = DoubleArray(points.size)
        for (i in 1 until points.size) {
            val a = points[i-1].point
            val b = points[i].point
            distance[i] = distance[i-1] + hypot(b.x-a.x,b.y-a.y)
            require(distance[i].isFinite() && distance[i] > distance[i-1])
        }
        val known = points.indices.filter { points[it].height != null }
        var cursor = 0
        profile = points.mapIndexed { i, point ->
            if (known.isEmpty()) return@mapIndexed point.copy(height = 0.0)
            if (cursor < known.lastIndex && known[cursor] < i) cursor++
            val next = known[cursor]
            val previous = known[max(0, cursor-1)]
            if (previous == next || i >= next) point.copy(height = points[next].height)
            else {
                val t = (distance[i]-distance[previous])/(distance[next]-distance[previous])
                point.copy(height = points[previous].height!!*(1-t) + points[next].height!!*t)
            }
        }
    }

    /** Interpolates the position and resolved elevation at distance [fraction] in 0 through 1. */
    fun sample(fraction: Double): FlightPoint {
        require(fraction in 0.0..1.0)
        val d = distance.last()*fraction
        val found = distance.asList().binarySearch(d)
        if (found >= 0) return profile[found]
        val i = -found-1
        return mix(profile[i-1], profile[i], (d-distance[i-1])/(distance[i]-distance[i-1]))
    }

    /** Smooths a camera target around abrupt bends at [fraction], preserving both endpoints. */
    fun camera(fraction: Double): FlightPoint {
        val center = sample(fraction)
        val radius = minOf(.04, fraction, 1-fraction)
        if (radius == 0.0) return center
        return mix(center, mix(sample(fraction-radius),sample(fraction+radius),.5),.5)
    }

    private fun mix(a: FlightPoint, b: FlightPoint, t: Double) = FlightPoint(
        ScenePoint(a.point.x*(1-t)+b.point.x*t,a.point.y*(1-t)+b.point.y*t),
        a.height!!*(1-t)+b.height!!*t,
    )
}

/** Adds [path] in pre-tilt pixels with rounded joins, base-plane [width] and opaque ARGB [color]. */
fun SurfaceGeometry.track(path: FlightPath, width: Double, color: Int) {
    require(width > 0 && width.isFinite() && color ushr 24 == 255)
    val profile = path.profile
    if (!reserve((profile.size-1)*2 + profile.size*12)) return
    val radius = width*.5
    for (i in profile.indices) {
        val a = profile[i]
        val p = a.point
        val z = a.height!!
        fun rim(j: Int) = ScenePoint(p.x+radius*cos(j*PI/6),p.y+radius*sin(j*PI/6))
        for (j in 0 until 12) {
            vertex(p,z,color)
            vertex(rim(j),z,color)
            vertex(rim((j+1)%12),z,color)
        }
        if (i == profile.lastIndex) break
        val b = profile[i+1]
        val q = b.point
        val end = b.height!!
        val dx = q.x-p.x
        val dy = q.y-p.y
        val length = hypot(dx,dy)
        val x = -dy/length*radius
        val y = dx/length*radius
        val left = ScenePoint(p.x+x,p.y+y)
        val right = ScenePoint(q.x-x,q.y-y)
        vertex(left,z,color)
        vertex(ScenePoint(p.x-x,p.y-y),z,color)
        vertex(right,end,color)
        vertex(left,z,color)
        vertex(right,end,color)
        vertex(ScenePoint(q.x+x,q.y+y),end,color)
    }
}
