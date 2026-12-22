/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.terrain.visibleParents
import kotlin.test.*

class VisibleParentsTest {
    @Test fun sameBoundsMayContainDifferentVisibleLayers() {
        val layers = listOf(0f to "hidden",1f to "one",.5f to "two",1f to "one",Float.NaN to "invalid")
        assertEquals(listOf("one","two"),layers.visibleParents({ it.first }, { it.second }))
    }
}
