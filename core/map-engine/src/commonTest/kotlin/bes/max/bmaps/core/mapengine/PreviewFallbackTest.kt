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
import bes.max.bmaps.core.mapengine.diagnostics.submitPreview
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import kotlin.test.*

class PreviewFallbackTest {
    @Test fun rejectedPreviewRetriesOnlyTheBaseMapOnce() {
        val frame = MirGraphicsFrame(640, 480, emptyList())
        val cache = MirSlotCache()
        val admission = GraphicsPreview(MapGraphicsMode.Relief, .5f, .5f).admit(frame, cache)
        val counts = mutableListOf<Int>()
        val submitted = admission.submitPreview(frame, cache) { staged, composed ->
            counts += staged.draws.size
            composed == null
        }
        assertEquals(listOf(2, 0), counts)
        assertSame(frame, submitted)
    }
}
