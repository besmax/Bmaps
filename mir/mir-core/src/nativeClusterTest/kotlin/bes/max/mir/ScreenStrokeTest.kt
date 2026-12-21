/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import bes.max.mir.graphics.ScreenStroke
import kotlin.test.*

class ScreenStrokeTest {
    private val geometry = PathGeometry.packed(doubleArrayOf(-1.0, 0.0, 0.0, .003, 1.0, 0.0))
    private val ramp = ColorRamp(0.0 to 0xff0000ff.toInt(), 1.0 to 0xffff0000.toInt())
    private val style = StrokeStyle(6.0, StrokePaint.Gradient("height", ramp, 0xff888888.toInt()))
    private val path = StyledPath("a", geometry, style, listOf(PathValues.vertices("height", doubleArrayOf(0.0,.5,1.0))))
    private val view = SceneViewport(Camera(0.0, 0.0, 50.0, 0.0), 120, 80)

    @Test fun physicalWidthSurvivesZoomAndClippingSamplesTheOriginalRamp() {
        val stroke = ScreenStroke(path, .001)
        val far = assertNotNull(stroke.project(view))
        assertEquals(1, far.edgeCount)
        val first = assertNotNull(far.draws(100)).first()
        val close = assertNotNull(stroke.project(view.copy(camera = Camera(0.0,0.0,500.0,0.0))))
        assertEquals(2, close.edgeCount)
        val next = assertNotNull(close.draws(100)).first()
        assertSame(first.image, next.image)
        assertEquals(8f, first.xy[7] - first.xy[1], .01f)
        assertEquals(8f, next.xy[7] - next.xy[1], .01f)
        assertTrue(assertNotNull(next.uv)[0] in .41f.. .46f)
        assertTrue(next.xy.all { it in -10f..130f })
        assertNull(close.draws(1))
        assertSame(first, far.draws(100)?.first())
    }

    @Test fun animationReusesProjectionAndDashGapsMove() {
        val stroke = ScreenStroke(path, .001)
        val projection = assertNotNull(stroke.project(view))
        val start = assertNotNull(projection.draws(100, 0.0))
        val moved = assertNotNull(projection.draws(100, 4.0))
        assertTrue(start.size > 3)
        assertFalse(start.first().xy.contentEquals(moved.first().xy))
        assertSame(start.first().image, moved.first().image)
        assertNull(projection.draws(1, 0.0))
        val exact = assertNotNull(stroke.project(view, tolerancePx = 0.0))
        assertEquals(2, exact.edgeCount)
    }

    @Test fun rotationAndViewportCullingLeaveNoPhantomStrokes() {
        val stroke = ScreenStroke(path, .001)
        val turned = assertNotNull(stroke.project(view.copy(camera = Camera(.0,.0,50.0,90.0))))
        val xy = assertNotNull(turned.draws(100)).first().xy
        assertEquals(8f, kotlin.math.abs(xy[0] - xy[6]), .01f)
        val outside = assertNotNull(stroke.project(view.copy(camera = Camera(8.0,8.0,50.0,0.0))))
        assertTrue(assertNotNull(outside.draws(100)).isEmpty())
    }

    @Test fun anisotropicProjectionKeepsSourcePhaseAndSharesStyleAcrossRuns() {
        val line = StyledPath("b", PathGeometry.packed(doubleArrayOf(.0,-.3, .0,.0, .0,.3)), style, listOf(PathValues.vertices("height", doubleArrayOf(.0, .5, 1.0))))
        fun quads() = assertNotNull(ScreenStroke(line).project(view, .0, 100.0)?.draws(100, .0))
        val first = quads()
        assertSame(first.first().image, quads().first().image)
        assertEquals(46f, first[3].xy[3], .01f)
    }
}
