/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapViewport
import kotlin.test.*

class FieldCatalogTest {
    @Test fun safeDistinctNamesAndIndependentWorkspaces() {
        val fields = fieldCatalog("one.bin\tOne\ntwo.bin\tTwo\n../bad.bin\tBad\none.bin\tRepeated")
        assertEquals(listOf("One","Two"),fields.map { it.name })
        val model = LabComparison()
        model.select(fields[0])
        val first = model.workspace(MapViewport())
        model.select(fields[1])
        assertNotSame(first,model.workspace(MapViewport()))
    }
}
