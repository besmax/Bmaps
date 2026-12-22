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

class PerspectiveTest {
    @Test fun planeRoundTripAndHorizon() {
        val p = ScenePoint(30.0, 60.0)
        val frame = GraphicsFrame(800, 600, emptyList())
        val flat = PerspectiveView(800, 600, 0)
        assertEquals(p, flat.ground(p))
        assertTrue(flat.compose(frame).packedGroups().isEmpty())
        val view = PerspectiveView(800, 600, 55)
        assertNull(view.ground(ScenePoint(0.0, -300.0)))
        val hit = assertNotNull(view.ground(p))
        assertTrue(hit.x < 0 && hit.y < 0)
        val actual = assertNotNull(view.project(hit))
        assertEquals(p.x, actual.x, 1e-8)
        assertEquals(p.y, actual.y, 1e-8)
        assertFailsWith<IllegalArgumentException> { view.compose(frame.copy(width = 799)) }
        assertContentEquals(intArrayOf(-4, 1, 55, 800, 600), view.compose(frame).packedGroups())
    }
}
