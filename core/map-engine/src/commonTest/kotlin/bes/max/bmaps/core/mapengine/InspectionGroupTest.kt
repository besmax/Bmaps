/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.tiles.VectorDetail
import bes.max.bmaps.core.mapengine.vector.inspectionGroup
import bes.max.bmaps.core.mapengine.vector.trimSharedInspections
import kotlin.test.*

class InspectionGroupTest {
    @Test fun shareOneDecodeWithinStyleLevelAndPreserveChildPlacement() {
        val west = inspectionGroup(TileKey(17,80,160),14)
        val east = inspectionGroup(TileKey(17,87,162),14)
        assertEquals(west.key,east.key)
        assertEquals(VectorDetail(8,7,2),east.detail)
        assertNotEquals(west.key,inspectionGroup(TileKey(17,88,162),14).key)
        assertNotEquals(west.key,inspectionGroup(TileKey(16,40,80),14).key)
        assertEquals(VectorDetail(),inspectionGroup(TileKey(12,40,80),14).detail)
    }

    @Test fun aSharedParentIsChargedOnceAndDroppedTogetherByLastUse() {
        val parents = listOf("north","south","north","west")
        val removed = mutableListOf<Int>()
        trimSharedInspections(parents.indices,10L,{ parents[it] },{ 5 }) { removed.add(it) }
        assertEquals(listOf(1),removed)
        removed.clear()
        trimSharedInspections(parents.indices,5L,{ parents[it] },{ 5 }) { removed.add(it) }
        assertEquals(setOf(0,1,2),removed.toSet())
    }
}
