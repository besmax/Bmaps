/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.graphics.MAX_QUADS
import bes.max.bmaps.core.mapengine.render.MirFrameGeometry
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class MirIosRasterPackingTest {
    @Test fun forwardsGeometryByReferenceInSubmissionOrder() {
        val image = MirPixels(1, 1, ByteArray(4))
        val draws = List(MAX_QUADS) { i ->
            MirGraphicsQuad(image, FloatArray(8) { i.toFloat() + it }, (i % 256) / 255f)
        }
        val geometry = MirFrameGeometry(draws)
        assertEquals(draws.size, geometry.size)
        for (index in draws.indices) {
            assertSame(draws[index].xy, geometry.xy(index))
            assertEquals(draws[index].opacity, geometry.opacity(index))
        }
    }
}
