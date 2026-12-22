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
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import kotlin.test.*

class TerrainFadeTest {
    @Test fun residentOutgoingTilesReceiveTerrainLightingUnderScreenIcons() {
        val window = MapWindow(0.0,0.0,1.0,1.0)
        val field = FieldTerrain(2000.0,floatArrayOf(0f,20f,20f,0f), emptyList(), emptyList(),2,2)
        val preview = GraphicsPreview(MapGraphicsMode.Terrain,.5f,.5f,42,window,field)
        val tile = MirGraphicsQuad(MirPixels(1,1,byteArrayOf(-1,-1,-1,-1)),
            floatArrayOf(0f,0f,800f,0f,800f,800f,0f,800f),1f)
        val cache = MirSlotCache()
        assertTrue(cache.render(MirGraphicsFrame(800,800,listOf(tile),rasterEnd = 1),{ _,_ -> true },{ true }))
        val icon = tile.copy(xy = floatArrayOf(1f,2f,14f,4f,12f,12f,0f,10f))
        val frame = MirGraphicsFrame(800,800,listOf(tile,icon),outgoing = listOf(tile.copy(opacity = .8f)),rasterEnd = 1)
        preview.bind(frame,window)
        val result = assertNotNull(preview.admit(frame,cache)).staged
        val packet = result.packedGroups()
        assertEquals(2,packet[6])
        assertEquals(7+4*21,packet.size)
        assertSame(icon,result.frame.draws.last())
        assertEquals(packet[13],packet[13+42])
    }
}
