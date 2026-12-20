/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir


import bes.max.mir.graphics.TextureImage
import bes.max.mir.graphics.TexturedQuad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet

private val paints = MutableStateFlow<Map<Int, TextureImage>>(emptyMap())

private fun sharedPaint(rgb: Int): TextureImage {
    paints.value[rgb]?.let { return it }
    val pixel = TextureImage(1, 1, byteArrayOf((rgb ushr 16).toByte(), (rgb ushr 8).toByte(), rgb.toByte(), -1))
    return paints.updateAndGet { current ->
        if (rgb in current) current
        else (if (current.size < 64) current else current - current.keys.first()) + (rgb to pixel)
    }.getValue(rgb)
}

/** Reusable tile geometry and one opaque texel per distinct RGB paint.
 * @property mesh Tile-local triangles in paint order.
 */
class VectorTileBatch(val mesh: VectorMesh) {
    private val visible = (0 until mesh.size).filter { mesh.color(it) ushr 24 != 0 && mesh.coverage(it) > 0 }
    private val palette = visible.map { mesh.color(it) and 0xffffff }.distinct().associateWith(::sharedPaint)

    /** Number of quads needed for the nontransparent draws. */
    val quadCount: Int get() = visible.size

    /** Project this tile using three physical pixel corners of its affine footprint.
     * Append the result after raster draws and before foreground overlays. Reject
     * the entire batch if the shared frame cannot accommodate its textures or quads.
     */
    fun project(topLeft: ScenePoint, topRight: ScenePoint, bottomLeft: ScenePoint): List<TexturedQuad> {
        val dx = (topRight.x - topLeft.x) / mesh.pixels
        val dy = (topRight.y - topLeft.y) / mesh.pixels
        val ex = (bottomLeft.x - topLeft.x) / mesh.pixels
        val ey = (bottomLeft.y - topLeft.y) / mesh.pixels
        return visible.map { i ->
            val xy = FloatArray(8)
            repeat(3) { corner ->
                val u = mesh.x(i, corner)
                val v = mesh.y(i, corner)
                xy[corner * 2] = (topLeft.x + u * dx + v * ex).toFloat()
                xy[corner * 2 + 1] = (topLeft.y + u * dy + v * ey).toFloat()
            }
            xy[6] = xy[4]
            xy[7] = xy[5]
            require(xy.all { (it * 2).isFinite() })
            val color = mesh.color(i)
            TexturedQuad(palette.getValue(color and 0xffffff), xy, (color ushr 24) / 255f * mesh.coverage(i))
        }
    }
}
