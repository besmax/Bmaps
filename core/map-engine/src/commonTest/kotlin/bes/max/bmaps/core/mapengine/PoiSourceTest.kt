/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.vector.sourcePoiIcon
import bes.max.bmaps.core.mapengine.vector.supportsPoiLayout
import kotlin.test.*

class PoiSourceTest {
    @Test fun specializedLayerSurvivesUnrecognizedClass() {
        assertEquals("transport", sourcePoiIcon("aerodrome_label", "international", null))
        assertEquals("outdoors", sourcePoiIcon("mountain_peak", "summit", null))
        assertEquals("other", sourcePoiIcon("poi", "gate", null))
    }

    @Test fun emptyOrUnboundedWindowsDoNotStartPlacement() {
        assertFalse(MapWindow(.2,.3,.2,.4).supportsPoiLayout())
        assertFalse(MapWindow(.2,.3,.4,Double.POSITIVE_INFINITY).supportsPoiLayout())
        assertTrue(MapWindow(-1.0,0.0,1.0,2.0).supportsPoiLayout())
    }
}
