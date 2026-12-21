/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*
import bes.max.mir.graphics.*

class BoundsCompositionTest {
    @Test fun staleHandleAfterResizeKeepsOnlyPrimary() {
        val frame = GraphicsFrame(64, 64, emptyList())
        val a = ThemeOutput(frame, Any())
        val control = MapComparison.Divider(72.0)
        val result = TextureSlotCache().stageComparison(a, a, control)
        assertTrue(result.packedGroups().isEmpty())
        assertSame(frame, result.frame)
    }
}
