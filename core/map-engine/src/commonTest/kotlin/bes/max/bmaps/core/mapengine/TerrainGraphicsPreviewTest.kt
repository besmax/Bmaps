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
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class TerrainGraphicsPreviewTest {
    @Test fun terrainFollowsOnlyTheBoundFrame() {
        val window = MapWindow(0.0,0.0,1.0,1.0)
        val frame = MirGraphicsFrame(640, 480, listOf(MirGraphicsQuad(MirPixels(1,1,byteArrayOf(-1,-1,-1,-1)),
            floatArrayOf(0f,0f,640f,0f,640f,480f,0f,480f),1f)), rasterEnd = 1)
        val source = GraphicsPreview(MapGraphicsMode.Terrain,.5f,.5f,42,window)
        source.bind(frame,window)
        assertNull(source.admit(frame.copy(),MirSlotCache()))
        val accepted = assertNotNull(source.admit(frame,MirSlotCache()))
        assertNotNull(accepted.handle?.surface)
        assertEquals(-5, accepted.staged.packedGroups().first())
    }
}
