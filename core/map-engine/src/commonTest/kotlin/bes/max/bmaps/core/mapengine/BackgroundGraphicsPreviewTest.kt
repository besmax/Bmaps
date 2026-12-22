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
import bes.max.bmaps.core.mapengine.diagnostics.tilted
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.render.withBackground
import androidx.compose.ui.graphics.Color
import kotlin.test.*

class BackgroundGraphicsPreviewTest {
    private val tile = MirGraphicsQuad(MirPixels(1,1,byteArrayOf(-1,-1,-1,-1)),
        floatArrayOf(120f,80f,520f,80f,520f,400f,120f,400f),1f)
    private val frame = MirGraphicsFrame(640,480,listOf(tile),rasterEnd = 1)
    private val area = MapWindow(0.0,0.0,1.0,1.0)

    @Test fun clearUsesThemeColorAndNeverBecomesTerrain() {
        for (mode in MapGraphicsMode.entries.filter { it.tilted }) {
            for (color in listOf(0xff101318.toInt(),0xfff5f8fa.toInt())) {
                val source = frame.withBackground(Color(color))
                val preview = GraphicsPreview(mode,.5f,.5f,55,area)
                preview.bind(source,area)
                val result = assertNotNull(preview.admit(source,MirSlotCache()))
                val packet = result.staged.packedGroups()
                assertEquals(2,packet[1])
                assertEquals(color,packet[5])
                assertSame(tile.image,result.staged.frame.draws.first().image)
                assertNull(result.handle?.surface?.pick(bes.max.mir.ScenePoint(320.0,20.0)))
                assertEquals(2,source.draws.size)
            }
        }
    }
}
