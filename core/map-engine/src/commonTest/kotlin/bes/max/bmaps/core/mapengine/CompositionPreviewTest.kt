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
import kotlin.test.*

class CompositionPreviewTest {
    @Test fun comparisonKeepsBaseAndPlacesBothSamplesAtTheSamePixel() {
        val frame = MirGraphicsFrame(640, 480, emptyList())
        val preview = CompositionPreview()
        val native = preview.compose(frame)
        val canvas = preview.reference(frame)
        assertTrue(frame.draws.isEmpty())
        assertEquals(1, canvas.draws.size)
        assertEquals(3, native.frame.draws.size)
        assertContentEquals(canvas.draws.first().xy, native.frame.draws.first().xy)
        assertContentEquals(intArrayOf(1,3,204,2,1), native.packedGroups())
        assertSame(canvas.draws.first().image, preview.reference(frame).draws.first().image)
        assertTrue(canvas.draws.single().image.opaque)
    }
}
