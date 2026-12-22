/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels

import bes.max.bmaps.core.mapengine.render.*
import bes.max.bmaps.core.mapengine.vector.*
import kotlin.test.*

class VectorVisibilityTest {
    @Test fun onlyPreparedQuadsInTheFrameCountAsAdmitted() {
        val image = MirPixels(1, 1, ByteArray(4))
        fun quad() = MirGraphicsQuad(image, FloatArray(8), 1f)
        val label = quad()
        val poi = PlacedVectorPoi(MapVectorPoi("food", MapPoint(.5, .5), 1f), quad())
        val frame = MirGraphicsFrame(10, 10, listOf(label, quad()))
        val report = vectorVisibility(frame, listOf(label), listOf(poi), 4, 2, 1, 16, 55)
        assertEquals(1, report.labelStrips)
        assertEquals(0, report.icons)
        assertEquals(1, report.rejected)
        assertEquals(4, report.candidates)
        assertEquals(1, report.evicted)
    }
}
