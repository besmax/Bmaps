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
import bes.max.bmaps.core.mapengine.diagnostics.canRefine
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import kotlin.test.*

class BudgetGraphicsPreviewTest {
    @Test fun tintCanDisplaceAPageThatAloneFitsTheEntireBudget() {
        val preview = GraphicsPreview(MapGraphicsMode.Divider, .5f, .5f)
        val cache = MirSlotCache()
        val tiny = MirPixels(1, 1, ByteArray(4))
        val image = MirPixels(2048, 1024, ByteArray(8 * 1024 * 1024), preview = tiny)
        val draw = MirGraphicsQuad(image, floatArrayOf(0f,0f,640f,0f,640f,480f,0f,480f), 1f)
        val frame = MirGraphicsFrame(640, 480, listOf(draw), rasterEnd = 1)
        val source = assertNotNull(preview.admit(frame, cache))
        val staged = source.staged.frame
        assertSame(tiny, staged.draws.first().image)
        assertTrue(cache.render(staged, { _, _ -> true }, { true }))
        assertTrue(source.canRefine(cache, frame, staged))
        val next = assertNotNull(preview.admit(frame, cache)).staged.frame
        assertSame(image, next.draws[0].image)
        assertSame(image, next.draws[1].image)
    }
}
