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

class MovingSurfaceTest {
    private val extent = MapWindow(0.0,0.0,1.0,1.0)
    private val page = MirGraphicsQuad(MirPixels(1,1,byteArrayOf(-1,-1,-1,-1)),
        floatArrayOf(0f,0f,800f,0f,800f,800f,0f,800f),1f)

    @Test fun delayedSubmissionKeepsItsOwnLightingAndWindow() {
        val frame = MirGraphicsFrame(800,800,listOf(page),rasterEnd = 1)
        val field = FieldTerrain(2000.0,floatArrayOf(0f,50f,50f,0f), emptyList(), emptyList(),2,2)
        val preview = GraphicsPreview(MapGraphicsMode.Terrain,.5f,.5f,42,extent,field)
        val original = preview.bind(frame,extent)
        val baseline = assertNotNull(original.admit(frame,MirSlotCache())).staged.packedGroups()
        val next = frame.copy()
        val updated = preview.bind(next,extent.copy(left = .2))
        assertContentEquals(baseline,assertNotNull(original.admit(frame,MirSlotCache())).staged.packedGroups())
        assertNull(updated.admit(frame,MirSlotCache()))
        assertNotNull(updated.admit(next,MirSlotCache()))
    }
}
