/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.overlay.hitPathTexture
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PathSamplingTest {
    @Test fun bilinearCoverageStopsAtTheAdjacentTexelCenter() {
        val image = MirPixels(3, 1, ByteArray(12).apply { this[7] = -1 })
        val draw = MirGraphicsQuad(image, floatArrayOf(0f,0f,30f,0f,30f,10f,0f,10f), 1f)
        assertFalse(draw.hitPathTexture(Offset(5f, 5f), 0f))
        assertTrue(draw.hitPathTexture(Offset(6f, 5f), 0f))
        assertTrue(draw.hitPathTexture(Offset(24f, 5f), 0f))
        assertFalse(draw.hitPathTexture(Offset(25f, 5f), 0f))
        assertFalse(draw.hitPathTexture(Offset(27f, 5f), 1f))
    }
}
