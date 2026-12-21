/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*
import bes.max.mir.graphics.*

class HeatmapCompositionTest {
    private val heat = Heatmap(2.0, 2.0, ColorRamp(0.0 to 0x00ff0000, 1.0 to 0xffff0000.toInt()))

    @Test fun kernelAddsBeforeNormalizationAndCropsAtPixelCenters() {
        val p = HeatPoint(1.5, 1.5, 1.0)
        val image = heat.render(3,3,listOf(p,p))
        assertEquals(255, image.rgba[19].toInt() and 255)
        assertEquals(143, image.rgba[23].toInt() and 255)
        assertEquals(image.rgba[23], image.rgba[20])
        val cropped = heat.render(1,1,listOf(p.copy(x = -.5, y = .5)))
        assertEquals(72, cropped.rgba[3].toInt() and 255)
        assertTrue(heat.render(8,8,emptyList()).rgba.all { it == 0.toByte() })
    }

    @Test fun rejectsInvalidOrExcessiveWork() {
        assertFailsWith<IllegalArgumentException> { HeatPoint(0.0,0.0,-1.0) }
        assertFailsWith<IllegalArgumentException> { heat.render(65535,65535,emptyList()) }
        assertFailsWith<IllegalArgumentException> { Heatmap(128.0,1.0,ColorRamp(0.0 to 0,1.0 to -1))
            .render(512,512,List(5000) { HeatPoint(256.0,256.0) }) }
    }
}
