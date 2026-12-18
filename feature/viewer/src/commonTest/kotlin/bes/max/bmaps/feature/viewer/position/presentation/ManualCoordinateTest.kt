/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.presentation

import bes.max.bmaps.core.datastore.CoordinateFormat.*
import bes.max.bmaps.core.mapengine.*
import kotlin.test.*

class ManualCoordinateTest {
    private val wgs = CoordinateSystemId.Wgs84
    private val decimal = CoordinateEntry(wgs, DECIMAL_DEGREES)
    private val quadrant = TilePyramid(ZoomRange(1, 1), 1, 0)

    @Test
    fun acceptsDisplayPairsInEverySavedAngularFormat() {
        for (id in listOf("EPSG:4326", "EPSG:4284", "EPSG:9475")) {
            val point = ProjectedCoordinate(32.75, -0.5, CoordinateSystemId(id))
            for (format in bes.max.bmaps.core.datastore.CoordinateFormat.entries) {
                val entry = CoordinateEntry(point.coordinateSystem, format)
                val displayed = assertNotNull(formatCoordinate(point, format))
                val axes = assertNotNull(entry.splitPair(displayed))
                assertEquals(point, entry.parse(axes.first, axes.second))
            }
        }
    }

    @Test
    fun acceptsDecimalCommasInSeparateFieldsAndUnambiguousPairs() {
        val expected = ProjectedCoordinate(-30.125, 60.25, wgs)
        assertEquals(expected, decimal.parse("60,25", "-30,125"))
        val axes = assertNotNull(decimal.splitPair("60,25; -30,125"))
        assertEquals(expected, decimal.parse(axes.first, axes.second))
        assertNull(decimal.splitPair("60,25,30,125"))
    }

    @Test
    fun pasteRequiresExactlyTwoCompleteAxes() {
        for (text in listOf("12.25, -33.5", "12.25\n−33.5", "12.25; -33.5", "12.25 -33.5")) {
            val axes = assertNotNull(decimal.splitPair(text))
            assertEquals(ProjectedCoordinate(-33.5, 12.25, wgs), decimal.parse(axes.first, axes.second))
        }
        for (text in listOf("12", "12,,34", "12,34,56", "12 34 m", "NaN 1", "12,181", "90.1 2", "1e2 2")) {
            assertNull(decimal.splitPair(text), text)
        }
    }

    @Test
    fun rejectsInvalidFieldsAndWrongFormats() {
        val dm = CoordinateEntry(wgs, DEGREES_MINUTES)
        val dms = CoordinateEntry(wgs, DEGREES_MINUTES_SECONDS)
        assertNull(dm.parse("12° 60′", "0° 00′"))
        assertNull(dms.parse("1 2 60", "0 0 0"))
        assertNull(dms.parse("0 0 0", "180 0 0.1"))
        assertNull(dm.splitPair("12.5, 34.5"))
        assertNull(decimal.parse("12 30", "1"))
        assertNull(CoordinateEntry(CoordinateSystemId("EPSG:0"), DECIMAL_DEGREES).parse("0", "0"))
        assertEquals(ProjectedCoordinate(1.0, -0.5, wgs), dms.parse("-0 30 0", "1 0 0"))
    }

    @Test
    fun preservesUneditedAxisPrecisionNearMapEdge() {
        val point = ProjectedCoordinate(32.12345647, 55.98765432, wgs)
        val axes = assertNotNull(formatCoordinateAxes(point, decimal.format))
        assertEquals(point.copy(y = 51.0), decimal.parse("51", axes.second, point))
        assertEquals(point.copy(x = 32.0), decimal.parse(axes.first, "32", point))
    }

    @Test
    fun mercatorUsesXThenYAndChecksMetres() {
        val point = ProjectedCoordinate(-235.5, 35.0, CoordinateSystemId.WebMercator)
        val entry = CoordinateEntry(point.coordinateSystem, DEGREES_MINUTES)
        val axes = assertNotNull(entry.splitPair(assertNotNull(formatCoordinate(point, entry.format))))
        assertEquals(point, entry.parse(axes.first, axes.second))
        assertNull(entry.parse("20037509", "0"))
    }

    @Test
    fun checksTransformedPositionAgainstActivePyramidIncludingEdges() {
        fun accepted(x: Double, y: Double) = quadrant.coveredCoordinate(ProjectedCoordinate(x, y, wgs))
        assertEquals(GeographicCoordinate(0.0, 0.0), accepted(0.0, 0.0))
        assertEquals(GeographicCoordinate(30.0, 45.0), accepted(45.0, 30.0))
        assertNull(accepted(-1.0, 30.0))
        assertNull(accepted(45.0, -1.0))
        assertNull(accepted(45.0, 86.0))
        assertNull(quadrant.coveredCoordinate(ProjectedCoordinate(1.0, 1.0, CoordinateSystemId.WebMercator)))
    }
}
