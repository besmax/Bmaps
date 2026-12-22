/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.diagnostics.GraphicsPreview
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.graphics.canRefine
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.vector.VectorInspectionState
import kotlin.test.*

class AcceptedGraphicsPreviewTest {
    private val cache = MirSlotCache()
    private val preview = GraphicsPreview(MapGraphicsMode.Lens, .5f, .5f)
    private fun page(): MirGraphicsQuad {
        val tiny = MirPixels(1, 1, ByteArray(4))
        val image = MirPixels(1024, 1100, ByteArray(1024 * 1100 * 4), preview = tiny)
        return MirGraphicsQuad(image, floatArrayOf(0f,0f,640f,0f,640f,480f,0f,480f), 1f)
    }

    @Test fun onlySuccessfulComparisonOwnsGestures() {
        val frame = MirGraphicsFrame(640, 480, listOf(page()))
        val lab = VectorInspectionState()
        val source = assertNotNull(preview.admit(frame, cache))
        lab.confirm(frame, source.staged.frame, source)
        assertEquals(MapGraphicsMode.Lens, lab.acceptedGraphics.value?.mode)
        lab.confirm(frame, frame, source)
        assertNull(lab.acceptedGraphics.value)
        lab.confirm(frame, source.staged.frame, source)
        lab.detach(frame)
        assertNull(lab.acceptedGraphics.value)
    }

    @Test fun refineBothSidesEvenWithAStationaryCamera() {
        val frame = MirGraphicsFrame(640, 480, listOf(page(), page()), rasterEnd = 2)
        fun submit(): Boolean {
            val source = assertNotNull(preview.admit(frame, cache))
            val staged = source.staged.frame
            assertTrue(cache.render(staged, { _, _ -> true }, { true }))
            return source.canRefine(cache, frame, staged)
        }
        assertTrue(submit())
        assertFalse(submit())
    }
}
