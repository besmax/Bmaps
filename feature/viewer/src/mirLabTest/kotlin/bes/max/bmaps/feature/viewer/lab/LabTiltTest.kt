/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import kotlin.test.*

class LabTiltTest {
    @Test fun tiltStartsFlatAndLeavingThePresetRestoresControls() {
        val options = LabOptions().choose(MirLabPreset.RASTER_ONLY)
        assertFalse(options.tiltEnabled)
        val enabled = options.toggleTilt()
        assertTrue(enabled.tiltEnabled)
        assertEquals(MapGraphicsMode.Perspective, enabled.graphics)
        assertEquals(0, enabled.pitch)
        val hidden = enabled.copy(pitch = 48, immersive = true)
        assertFalse(hidden.choose(MirLabPreset.TRACK).immersive)
        assertFalse(hidden.toggleTilt().immersive)
        assertEquals(0, hidden.toggleTilt().pitch)
        assertTrue(hidden.toggleTilt().tiltEnabled.not())
    }
}
