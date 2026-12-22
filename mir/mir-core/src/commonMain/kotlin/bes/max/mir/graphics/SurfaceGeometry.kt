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

/** Builds depth-tested solids in the same pre-tilt pixel space as a terrain mesh. */
class SurfaceGeometry internal constructor(private val frame: GraphicsFrame, terrain: IntArray) {
    private var data = terrain.copyOf()
    private var used = data.size
    private var failed = false

    /**
     * Adds walls and a flat roof over a strictly convex [footprint] of 3 to 64 distinct
     * vertices in either winding. [base] and [roof] are absolute elevations in pixels.
     * [color] is opaque ARGB. [shadow] adds a projected roof silhouette on a flat base.
     */
    fun extrude(footprint: List<ScenePoint>, base: Double, roof: Double, color: Int, shadow: Boolean = false) {
        require(footprint.size in 3..64 && base.isFinite() && roof.isFinite() && base < roof)
        require(color ushr 24 == 255)
        if (failed) return
        val n = footprint.size
        val faces = (n-2) * (if (shadow) 2 else 1) + n*2
        if (!reserve(faces)) return
        var winding = 0.0
        for (i in footprint.indices) {
            val a = footprint[i]
            val b = footprint[(i+1)%n]
            for (j in footprint.indices) {
                if (j == i || j == (i+1)%n) continue
                val c = footprint[j]
                val cross = (b.x-a.x)*(c.y-a.y) - (b.y-a.y)*(c.x-a.x)
                if (winding == 0.0) winding = sign(cross)
                require(cross.isFinite() && cross*winding > 0)
            }
        }
        fun cap(points: List<ScenePoint>, elevation: Double, tint: Int) {
            for (i in 2 until n) {
                vertex(points[0], elevation, tint)
                vertex(points[i-1], elevation, tint)
                vertex(points[i], elevation, tint)
            }
        }
        if (shadow) {
            val distance = roof-base
            cap(footprint.map { ScenePoint(it.x+distance*.6, it.y+distance*.4) }, base, 0x50000000)
        }
        cap(footprint, roof, color)
        for (i in footprint.indices) {
            val a = footprint[i]
            val b = footprint[(i+1)%n]
            val dx = b.x-a.x
            val dy = b.y-a.y
            val diffuse = max(0.0, winding*(dx*.4-dy*.6)/hypot(dx,dy))
            val light = .48 + diffuse*.6
            fun channel(shift: Int) = (((color ushr shift) and 255)*light).roundToInt() shl shift
            val wall = 0xff000000.toInt() or channel(16) or channel(8) or channel(0)
            vertex(a, base, wall)
            vertex(b, base, wall)
            vertex(b, roof, wall)
            vertex(a, base, wall)
            vertex(b, roof, wall)
            vertex(a, roof, wall)
        }
    }

    /**
     * Adds one opaque, depth-tested face with [color] in ARGB. [a], [b] and [c] are
     * pre-tilt pixel positions. [za], [zb] and [zc] are their respective absolute pixel
     * elevations. Equal planar positions allow vertical faces. Exceeding the shared mesh
     * budget rejects the whole decorated surface. Picking still targets the ground.
     */
    fun triangle(a: ScenePoint, za: Double, b: ScenePoint, zb: Double, c: ScenePoint, zc: Double, color: Int) {
        require(color ushr 24 == 255 && za.isFinite() && zb.isFinite() && zc.isFinite())
        if (!reserve(1)) return
        vertex(a, za, color)
        vertex(b, zb, color)
        vertex(c, zc, color)
    }

    internal fun reserve(triangles: Int): Boolean {
        val maximum = 5 + 49152*7
        if (triangles > (maximum-used)/21) failed = true
        if (failed) return false
        if (used+triangles*21 > data.size) {
            data = data.copyOf(min(maximum, max(used+triangles*21, data.size*2)))
        }
        return true
    }

    internal fun vertex(p: ScenePoint, z: Double, argb: Int) {
        if (abs(p.x) > 16777216 || abs(p.y) > 16777216 || !(abs(z) <= 16777216)) failed = true
        data[used++] = frame.draws.size
        data[used++] = p.x.toFloat().toBits()
        data[used++] = p.y.toFloat().toBits()
        data[used++] = z.toFloat().toBits()
        data[used++] = 0
        data[used++] = 0
        data[used++] = argb
    }

    internal fun finish(): ComposedFrame? {
        if (failed || frame.draws.map { it.image }.distinct().size >= 64) return null
        return ComposedFrame(frame.copy(draws = frame.draws + white), data.copyOf(used))
    }

    private companion object {
        val white = TexturedQuad(TextureImage(1,1,byteArrayOf(-1,-1,-1,-1)),
            floatArrayOf(0f,0f,1f,0f,1f,1f,0f,1f), 1f)
    }
}
