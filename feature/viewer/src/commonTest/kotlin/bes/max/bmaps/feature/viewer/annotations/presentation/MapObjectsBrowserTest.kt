/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import kotlin.test.*

class MapObjectsBrowserTest {
    private val marker = BrowserObject("same", "Bay", AnnotationKind.MARKER, false)
    private val route = BrowserObject("same", "Bay trail", AnnotationKind.LINE, true,
        MapRouteItem("same", "Bay trail", 1, 2))
    private val area = BrowserObject("lake", "Lake", AnnotationKind.POLYGON, true)
    private val rows = listOf(marker, route, area)

    @Test fun categorySearchAndViewAreIndependent() {
        assertEquals(listOf(marker), rows.filteredObjects(AnnotationKind.MARKER, "", false))
        assertEquals(listOf(marker, route), rows.filteredObjects(null, " BAy ", false))
        assertEquals(listOf(route), rows.filteredObjects(null, "bay", true))
        assertEquals(emptyList(), rows.filteredObjects(AnnotationKind.MARKER, "bay", true))
        assertEquals(rows, rows.filteredObjects(null, "", false))
        assertNotEquals(marker.key, route.key)
    }

    @Test fun viewIncludesBoundaryCrossingsAndEnclosingAreas() {
        val size = IntSize(100, 100)
        assertTrue(size.intersectsObject(listOf(Offset(0f, 100f)), false))
        assertFalse(size.intersectsObject(listOf(Offset(101f, 50f)), false))
        assertTrue(size.intersectsObject(listOf(Offset(-10f, 10f), Offset(120f, 10f)), false))
        assertFalse(size.intersectsObject(listOf(Offset(-20f, 10f), Offset(10f, -20f)), false))
        val ring = listOf(Offset(-1f, -1f), Offset(101f, -1f), Offset(101f, 101f), Offset(-1f, 101f))
        assertFalse(size.intersectsObject(ring, false))
        assertTrue(size.intersectsObject(ring, true))
        assertFalse(IntSize.Zero.intersectsObject(ring, true))
    }
}
