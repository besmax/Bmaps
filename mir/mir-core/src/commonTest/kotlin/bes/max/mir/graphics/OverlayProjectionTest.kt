/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint
import kotlin.test.*

class OverlayProjectionTest {
    @Test fun nonSquareWorldRoundTripsThroughPitchAndRotation() {
        val projection = OverlayProjection(900, 600, -2.0, 0.0, 8.0, 3.0, 39.0, PerspectiveView(900, 600, 55))
        val screen = assertNotNull(projection.project(3.2, 1.1))
        val point = assertNotNull(projection.ground(screen.x, screen.y))
        assertEquals(3.2, point.x, 1e-8)
        assertEquals(1.1, point.y, 1e-8)
        assertNull(projection.ground(Double.NaN, 0.0))
    }

    @Test fun submittedQuadIncludesEdgesAndHonorsTolerance() {
        val quad = TexturedQuad(TextureImage(1, 1, ByteArray(4)),
            floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f), 1f)
        assertTrue(quad.hitGeometry(10.0, 5.0))
        assertFalse(quad.hitGeometry(11.0, 5.0))
        assertTrue(quad.hitGeometry(11.0, 5.0, 1.0))
        assertFalse(quad.copy(xy = FloatArray(8)).hitGeometry(0.0, 0.0))
    }
}
