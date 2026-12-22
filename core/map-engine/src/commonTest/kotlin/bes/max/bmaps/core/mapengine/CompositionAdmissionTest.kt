/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.diagnostics.CompositionPreview
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import kotlin.test.*

class CompositionAdmissionTest {
    @Test fun optionalPreviewCannotOverrunTheBaseFrame() {
        val pixels = MirPixels(1,1, byteArrayOf(0,0,0,-1))
        val draw = MirGraphicsQuad(pixels, floatArrayOf(0f,0f,8f,0f,8f,8f,0f,8f), 1f)
        val frame = MirGraphicsFrame(8,8, List(9998) { draw })
        val preview = CompositionPreview()
        assertNull(preview.admit(frame, MirSlotCache()))
        val full = frame.copy(draws = List(10000) { draw })
        assertSame(full, preview.reference(full))
    }
}
