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
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.graphics.PerspectiveEffect
import bes.max.bmaps.core.mapengine.diagnostics.canvasReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class PerspectiveEffectTest {
    @Test fun canvasWithoutAnExplicitPreviewKeepsTheOriginalFrame() {
        val frame = MirGraphicsFrame(640, 480, emptyList())
        assertSame(frame, canvasReference(frame, null))
    }

    @Test fun ordinaryTiltStagesTheBaseAndKeepsTheProjectionWithoutInspection() {
        val tile = MirGraphicsQuad(MirPixels(1, 1, byteArrayOf(1, 2, 3, -1)),
            floatArrayOf(0f, 0f, 640f, 0f, 640f, 480f, 0f, 480f), 1f)
        val frame = MirGraphicsFrame(640, 480, listOf(tile), rasterEnd = 1)
        assertNull(PerspectiveEffect(0).admit(frame, MirSlotCache()))
        val admitted = assertNotNull(PerspectiveEffect(55).admit(frame, MirSlotCache()))
        assertEquals(55, admitted.handle?.view?.pitch)
        assertSame(tile.image, admitted.primary?.draws?.single()?.image)
        assertSame(admitted.original, admitted.staged)
    }
}
