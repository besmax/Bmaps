/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.diagnostics.canvasDraws
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import kotlin.test.*

class CanvasGraphicsPreviewTest {
    private fun quad() = MirGraphicsQuad(
        MirPixels(1, 1, byteArrayOf(0, 0, 0, -1)), floatArrayOf(0f,0f,1f,0f,1f,1f,0f,1f), 1f,
    )

    @Test fun rapidZoomRetainsBackdropAndOutgoingUnderOverlays() {
        val background = quad()
        val retained = quad()
        val incoming = quad()
        val outgoing = quad()
        val marker = quad()
        val frame = MirGraphicsFrame(1, 1, listOf(background, incoming, marker),
            outgoing = listOf(outgoing), rasterEnd = 2, backdrop = listOf(retained), rasterStart = 1)
        assertEquals(listOf(background, retained, incoming, outgoing, marker), frame.canvasDraws())
        val settled = frame.copy(backdrop = emptyList(), outgoing = emptyList())
        assertSame(settled.draws, settled.canvasDraws())
    }

    @Test fun missingIncomingTilesDoNotExposeTheBackground() {
        val retained = quad()
        val frame = MirGraphicsFrame(1, 1, emptyList(), backdrop = listOf(retained))
        assertEquals(listOf(retained), frame.canvasDraws())
    }
}
