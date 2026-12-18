/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine


import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VectorLabStateTest {
    @Test fun comparisonDefaultsToCpuAndDoesNotLeakAcrossViewers() {
        val viewer = RasterMapRenderer()
        val lab = RasterMapRenderer()
        assertEquals(MapVectorPath.Cpu, lab.vectorPath.value)
        lab.setVectorInspection(true)
        lab.setVectorPath(MapVectorPath.Split)
        lab.setVectorCategoryVisible("food", false)
        assertTrue("food" in lab.hiddenVectorCategories.value)
        assertEquals(MapVectorPath.Cpu, viewer.vectorPath.value)
        assertTrue(viewer.hiddenVectorCategories.value.isEmpty())
        lab.setVectorInspection(false)
        assertEquals(MapVectorPath.Cpu, lab.vectorPath.value)
        assertEquals(null, lab.selectedVectorFeature.value)
    }
}
