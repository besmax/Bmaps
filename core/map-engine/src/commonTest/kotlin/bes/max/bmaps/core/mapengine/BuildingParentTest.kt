/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.terrain.BuildingParent
import bes.max.bmaps.core.mapengine.terrain.parentWindow
import bes.max.bmaps.core.mapengine.tiles.VectorDetail
import kotlin.test.*

class BuildingParentTest {
    @Test fun childrenOfSameParentCollapseOnlyWithinOneLayer() {
        val west = parentWindow(0,0,2.0,2.0,VectorDetail(2,0,0))
        val east = parentWindow(1,0,2.0,2.0,VectorDetail(2,1,0))
        val items = listOf("a" to west,"a" to east,"b" to east)
        assertEquals(2,items.distinctBy { BuildingParent(it.first,it.second) }.size)
    }
}
