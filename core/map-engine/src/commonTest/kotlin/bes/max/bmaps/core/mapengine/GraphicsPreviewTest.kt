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

class GraphicsPreviewTest {
    private val map = MirGraphicsFrame(640,480,listOf(MirGraphicsQuad(
        MirPixels(1,1,byteArrayOf(0,0,0,-1)),floatArrayOf(0f,0f,640f,0f,640f,480f,0f,480f),1f,
    )), rasterEnd = 1)

    @Test fun gpuSamplesKeepTheBaseMapAndSelectTheirEffect() {
        for ((mode, tag) in listOf(
            MapGraphicsMode.Glow to -1, MapGraphicsMode.Divider to -2,
            MapGraphicsMode.Lens to -2, MapGraphicsMode.Relief to -3,
        )) {
            val preview = GraphicsPreview(mode, .5f, .5f)
            val staged = assertNotNull(preview.admit(map,MirSlotCache())).staged
            assertSame(map.draws.first(), staged.frame.draws.first())
            val words = staged.packedGroups()
            assertEquals(tag,words[words.size-5])
        }
    }

    @Test fun heatmapAndReferenceReusePreparedArtwork() {
        val preview = GraphicsPreview(MapGraphicsMode.Heatmap,.5f,.5f)
        val native = assertNotNull(preview.admit(map,MirSlotCache())).staged.frame
        assertSame(preview.reference(map).draws.last().image,native.draws.last().image)
        assertEquals(2,native.draws.size)
    }
}
