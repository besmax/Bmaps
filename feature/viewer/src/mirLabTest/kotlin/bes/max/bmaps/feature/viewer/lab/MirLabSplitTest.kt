/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class MirLabSplitTest {
    @Test fun halvesHaveEqualPhysicalDimensionsAndReserveOddPixelForDivider() {
        assertEquals(IntSize(900, 699), labPaneSize(IntSize(900,1399), true, false))
        assertEquals(IntSize(699, 900), labPaneSize(IntSize(1399,900), true, true))
        assertEquals(IntSize(900, 1399), labPaneSize(IntSize(900,1399), false, false))
    }
}
