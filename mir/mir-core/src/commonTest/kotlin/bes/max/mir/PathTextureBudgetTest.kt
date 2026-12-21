/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.Test
import kotlin.test.assertNull

class PathTextureBudgetTest {
    @Test fun skipNativeWorkWhenTextureExceedsOutputBudget() {
        val line = StyledPath("a", PathGeometry(listOf(ScenePoint(0.0, 0.0), ScenePoint(1.0, 1.0))),
            StrokeStyle(1.0, StrokePaint.Solid(-1)))
        val view = SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 10, 10)
        assertNull(line.rasterize(view, maxBytes = 399))
        assertNull(line.rasterize(view.copy(width = 32768, height = 8192)))
    }
}
