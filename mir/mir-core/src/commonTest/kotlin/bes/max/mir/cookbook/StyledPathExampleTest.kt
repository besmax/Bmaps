/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.cookbook

import bes.max.mir.*
import kotlin.test.Test
import kotlin.test.assertEquals

class StyledPathExampleTest {
    @Test fun switchPaintWithoutRebuildingThePath() {
        val geometry = PathGeometry(listOf(ScenePoint(0.0, 0.0), ScenePoint(10.0, 5.0)))
        val blue = 0xff0000ff.toInt()
        val red = 0xffff0000.toInt()
        val style = StrokeStyle(6.0, StrokePaint.Solid(blue))
        val route = StyledPath("route", geometry, style)
        assertEquals(blue, route.colorAt(0, .5))

        val data = listOf(PathValues.vertices("level", doubleArrayOf(0.0, 10.0)))
        val measured = StyledPath(route.id, geometry, style, data)
        val paint = StrokePaint.Gradient("level", ColorRamp(0.0 to blue, 10.0 to red), 0)
        val gradient = measured.withStyle(style.copy(paint = paint))
        assertEquals(0xff800080.toInt(), gradient.colorAt(0, .5))
    }
}
