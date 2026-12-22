/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

/** Test screen [x], [y] against both nondegenerate triangles with optional [margin] pixels.
 * This geometry check ignores texture alpha.
 */
fun TexturedQuad.hitGeometry(x: Double, y: Double, margin: Double = 0.0): Boolean {
    if (xy.size != 8 || !x.isFinite() || !y.isFinite() || !margin.isFinite() || margin < 0) return false
    return hitTriangle(xy, 0, 2, 4, x, y, margin) || hitTriangle(xy, 0, 4, 6, x, y, margin)
}

private fun hitTriangle(xy: FloatArray, a: Int, b: Int, c: Int, x: Double, y: Double, margin: Double): Boolean {
    fun side(i: Int, j: Int, x: Double, y: Double): Double =
        (xy[j].toDouble() - xy[i]) * (y - xy[i + 1]) - (xy[j + 1].toDouble() - xy[i + 1]) * (x - xy[i])
    val winding = side(a, b, xy[c].toDouble(), xy[c + 1].toDouble())
    if (winding == 0.0) return false
    val ab = side(a, b, x, y)
    val bc = side(b, c, x, y)
    val ca = side(c, a, x, y)
    if (if (winding > 0) minOf(ab, bc, ca) >= 0 else maxOf(ab, bc, ca) <= 0) return true
    if (margin == 0.0) return false

    fun nearEdge(i: Int, j: Int): Boolean {
        val dx = xy[j].toDouble() - xy[i]
        val dy = xy[j + 1].toDouble() - xy[i + 1]
        val px = x - xy[i]
        val py = y - xy[i + 1]
        val t = ((px * dx + py * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        val gapX = px - t * dx
        val gapY = py - t * dy
        return gapX * gapX + gapY * gapY <= margin * margin
    }
    return nearEdge(a, b) || nearEdge(b, c) || nearEdge(c, a)
}
