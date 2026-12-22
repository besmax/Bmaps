/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.vector.MapVectorFeature
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.feature.viewer.lab.presentation.toLabDetails
import bes.max.bmaps.feature.viewer.lab.presentation.vectorLabCategories
import kotlin.test.Test
import kotlin.test.assertEquals

class VectorLabDisplayTest {
    @Test fun splitRequiresExplicitSelection() {
        val renderer = MapRenderer()
        assertEquals(MapVectorPath.Cpu, renderer.vectorPath.value)
        renderer.setVectorInspection(true)
        assertEquals(MapVectorPath.Cpu, renderer.vectorPath.value)
        renderer.setVectorPath(MapVectorPath.Split)
        assertEquals(MapVectorPath.Split, renderer.vectorPath.value)
        renderer.setVectorInspection(false)
        assertEquals(MapVectorPath.Cpu, renderer.vectorPath.value)
    }

    @Test fun hiddenCategoriesCanBeRestoredEvenWhenNoTilesReportThem() {
        val categories = vectorLabCategories(setOf("shop", "park"), setOf("shop", "transit"))
        assertEquals(listOf("park" to true, "shop" to false, "transit" to false),
            categories.map { it.id to it.visible })
    }

    @Test fun featureDetailsPreserveSourceValuesAndSortAttributeNames() {
        val feature = MapVectorFeature("transportation", null, mapOf("rank" to "0", "name" to "Мост"))
        val details = feature.toLabDetails()
        assertEquals(null, details.id)
        assertEquals("transportation", details.layer)
        assertEquals(listOf("name" to "Мост", "rank" to "0"), details.attributes.map { it.name to it.value })
    }
}
