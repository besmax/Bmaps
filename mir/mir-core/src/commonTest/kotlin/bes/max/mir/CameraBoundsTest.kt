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

class CameraBoundsTest {
    private val bounds = SceneBounds(-50.0, 10.0, 75.0, 60.0)

    @Test fun outwardResistanceIsIndependentOfEventFrequencyAndReversesImmediately() {
        val once = elasticAxis(10.0, -40.0, 10.0, 100.0, 12.0)
        var split = 10.0
        repeat(40) { split = elasticAxis(split, -1.0, 10.0, 100.0, 12.0) }
        assertEquals(once, split, 1e-10)
        kotlin.test.assertTrue(once > -2.0 && once < 10.0)
        assertEquals(once + 1.0, elasticAxis(once, 1.0, 10.0, 100.0, 12.0))
        assertEquals(10.0, elasticAxis(20.0, -10.0, 10.0, 100.0, 12.0))
    }

    @Test fun centerInsideKeepsScaleAndRotationEvenWhenViewportIsLargerThanWorld() {
        val camera = Camera(-100.0, 200.0, .1, 37.0)
        val corner = camera.copy(centerX = -50.0, centerY = 60.0)
        assertEquals(corner, bounds.centerInside(camera))
        assertEquals(corner, bounds.centerInside(corner))
    }
}
