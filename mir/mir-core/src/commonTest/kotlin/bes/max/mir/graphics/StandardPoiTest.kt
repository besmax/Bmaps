/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import kotlin.test.*

class StandardPoiTest {
    @Test fun detailAndFallbackAreExplicit() {
        assertTrue(StandardPoi.visible("health", 14))
        assertFalse(StandardPoi.visible("bicycle_parking", 14))
        assertTrue(StandardPoi.visible("bicycle_parking", 17))
        assertFalse(StandardPoi.visible("unknown", 21))
        assertTrue(StandardPoi.visible("unknown", 21, includeOther = true))
    }

    @Test fun fullCatalogSharesFourStablePages() {
        val pages = StandardPoi.pages()
        val icons = listOf("other","food","lodging","transport","health","outdoors","shopping",
            "parking","bicycle_parking","water","toilets","cafe","education","culture","fuel","information")
        val regions = icons.map(pages::region)
        assertEquals(16, regions.toSet().size)
        assertEquals(4, regions.distinctBy { it.image }.size)
        icons.forEachIndexed { index, key -> assertSame(regions[index], pages.region(key)) }
    }
}
