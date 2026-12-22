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
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import kotlin.test.*

class FlightRibbonGraphicsPreviewTest {
    @Test fun oneDepthLayerAndResidentMaterial() {
        val window = MapWindow(0.0,0.0,1.0,1.0)
        val frame = MirGraphicsFrame(640, 480, listOf(MirGraphicsQuad(MirPixels(1,1,byteArrayOf(0,0,0,-1)),
            floatArrayOf(0f,0f,640f,0f,640f,480f,0f,480f),1f)), rasterEnd = 1)
        val cache = MirSlotCache()
        val source = GraphicsPreview(MapGraphicsMode.Flight,.5f,.5f,42,window)
        source.bind(frame,window)
        val result = assertNotNull(source.admit(frame,cache)).staged
        val uploaded = mutableMapOf<Int,MirPixels>()
        assertTrue(cache.render(result.frame,{ slot,image -> uploaded[slot] = image; true }) { slots ->
            assertSame(result.frame.draws.last().image,uploaded[slots.last()])
            true
        })
        val words = result.packedGroups()
        val colors = (5 until words.size step 7).filter { words[it] == 1 }.map { words[it+6] }
        assertEquals(1, colors.distinct().size)
    }
}
