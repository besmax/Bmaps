/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class StyledPathRasterTest {
    private val geometry = PathGeometry(listOf(
        ScenePoint(-8.0, 0.0), ScenePoint(8.0, 0.0), ScenePoint(-8.0, 3.0), ScenePoint(8.0, 3.0),
    ), intArrayOf(2))
    private val view = SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 9, 9)
    private val ramp = ColorRamp(0.0 to 0xffff0000.toInt(), 8.0 to 0xff00ff00.toInt(), 16.0 to 0xff0000ff.toInt())

    @Test fun renderVertexAndEdgeChannelsAcrossBreaks() {
        val path = StyledPath("track", geometry, StrokeStyle(1.0, StrokePaint.Gradient("height", ramp, 0)), listOf(
            PathValues.vertices("height", doubleArrayOf(0.0, 16.0, Double.NaN, 16.0)),
            PathValues.segments("speed", doubleArrayOf(16.0, 8.0)),
        ))
        val height = assertNotNull(path.rasterize(view))
        assertEquals(9, height.width)
        assertEquals(9, height.height)
        for (x in 0..8) assertEquals(path.colorAt(0, (x + 4) / 16.0), height.rgba.pixel(x, 4))
        assertEquals(0, height.rgba.pixel(4, 7))
        val speed = path.withStyle(StrokeStyle(1.0, StrokePaint.Gradient("speed", ramp, 0)))
        val image = assertNotNull(speed.rasterize(view))
        assertEquals(speed.colorAt(0, .5), image.rgba.pixel(4, 4))
        assertEquals(0, image.rgba.pixel(4, 5))
        assertEquals(speed.colorAt(1, .5), image.rgba.pixel(4, 7))
    }

    @Test fun rotateSolidAndPremultiply() {
        val path = StyledPath("track", geometry, StrokeStyle(1.0, StrokePaint.Solid(0x80ff0000.toInt())))
        val image = assertNotNull(path.rasterize(view.copy(camera = Camera(1.0, 0.0, 2.0, 90.0))))
        assertEquals(0x80800000.toInt(), image.rgba.pixel(4, 0))
        assertEquals(0, image.rgba.pixel(0, 4))
    }

    private fun ByteArray.pixel(x: Int, y: Int): Int {
        val start = (9 * y + x) * 4
        fun byte(i: Int) = this[start + i].toInt() and 255
        return (byte(3) shl 24) or (byte(0) shl 16) or (byte(1) shl 8) or byte(2)
    }
}
