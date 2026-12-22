/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class LabGraphicsTest {
    @Test fun changingPresetReleasesTheComparisonHandle() {
        val options = LabOptions(preset = MirLabPreset.RASTER_ONLY, graphics = MapGraphicsMode.Lens)
        assertEquals(MapGraphicsMode.Off, options.choose(MirLabPreset.TRACK).graphics)
    }

    @Test fun onlyTheRingCapturesLensDrags() {
        val size = IntSize(500, 500)
        val center = Offset(.5f, .5f)
        fun captures(x: Float) = MapGraphicsMode.Lens.captures(size, center, Offset(x, 250f), 5f)
        assertFalse(captures(250f))
        assertTrue(captures(350f))
        assertFalse(captures(400f))
    }
}
