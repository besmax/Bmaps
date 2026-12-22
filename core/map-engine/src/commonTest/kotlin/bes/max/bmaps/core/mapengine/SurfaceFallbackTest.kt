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
import bes.max.bmaps.core.mapengine.terrain.previewFlightPose
import kotlin.test.*

class SurfaceFallbackTest {
    private val extent = MapWindow(0.0,0.0,1.0,1.0)
    private val field = FieldTerrain(2000.0,FloatArray(4), emptyList(), emptyList(),2,2)
    private val page = MirGraphicsQuad(MirPixels(1,1,byteArrayOf(-1,-1,-1,-1)),
        floatArrayOf(0f,0f,800f,0f,800f,800f,0f,800f),1f)

    @Test fun flightCannotStartOnRoutelessSurface() {
        val frame = MirGraphicsFrame(800,800,listOf(page),rasterEnd = 1)
        val preview = GraphicsPreview(MapGraphicsMode.Flight,.5f,.5f,42,extent,field)
        preview.bind(frame,extent)
        assertNull(preview.admit(frame,MirSlotCache()))
        assertEquals(MapViewport(MapPoint(.5,.5),1.0),previewFlightPose(extent,1.0,.3,field))
    }

    @Test fun screenImagesNeverBecomeTheGround() {
        val frame = MirGraphicsFrame(800,800,listOf(page))
        val preview = GraphicsPreview(MapGraphicsMode.Terrain,.5f,.5f,42,extent,field)
        preview.bind(frame,extent)
        assertNull(preview.admit(frame,MirSlotCache()))
    }
}
