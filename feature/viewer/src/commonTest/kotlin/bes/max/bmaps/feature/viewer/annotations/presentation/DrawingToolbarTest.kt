/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import kotlin.test.*

class DrawingToolbarTest {
    private val a = GeographicCoordinate(0.0, 179.5)
    private val b = GeographicCoordinate(0.0, -179.5)
    private val c = GeographicCoordinate(1.0, -179.5)
    private val line = Annotation(kind = AnnotationKind.LINE, coordinates = listOf(a, b, c))
    private val polygon = line.copy(kind = AnnotationKind.POLYGON)

    @Test fun lineUsesShortDateLineCrossingAndStaysOpen() {
        val measurement = line.drawingMeasurement()
        assertEquals(222390.0, measurement.meters, 5.0)
        assertNull(measurement.squareMeters)
        assertTrue(measurement.enoughPoints)
    }

    @Test fun polygonClosesOnceAndAreaIsIndependentOfDirection() {
        for (points in listOf(listOf(a, b, c), listOf(c, b, a))) {
            val measurement = polygon.copy(coordinates = points).drawingMeasurement()
            assertEquals(379640.0, measurement.meters, 10.0)
            assertEquals(6.1825e9, assertNotNull(measurement.squareMeters), 1e6)
            assertTrue(measurement.enoughPoints)
        }
    }

    @Test fun incompleteDraftsNeverCloseOrFinishEarly() {
        val empty = line.copy(coordinates = emptyList()).drawingMeasurement()
        assertEquals(0.0, empty.meters)
        assertFalse(empty.enoughPoints)
        assertFalse(line.copy(coordinates = listOf(a)).drawingMeasurement().enoughPoints)
        assertTrue(line.copy(coordinates = listOf(a, b)).drawingMeasurement().enoughPoints)
        val open = polygon.copy(coordinates = listOf(a, b)).drawingMeasurement()
        assertFalse(open.enoughPoints)
        assertNull(open.squareMeters)
        assertEquals(111195.0, open.meters, 3.0)
    }

    @Test fun centerActionNeedsBothModeAndAvailablePosition() {
        val state = AnnotationEditorState(draft = line, history = listOf(line), redoHistory = listOf(polygon))
        val tap = state.drawingActions(centerAvailable = true)
        assertTrue(tap.undo && tap.redo && tap.finish)
        assertFalse(tap.addCenter)
        val center = state.copy(centerMode = true)
        assertFalse(center.drawingActions(false).addCenter)
        assertTrue(center.drawingActions(true).addCenter)
        val busy = center.copy(busy = true).drawingActions(true)
        assertFalse(busy.undo || busy.redo || busy.addCenter || busy.finish)
        val fresh = AnnotationEditorState(draft = polygon.copy(coordinates = listOf(a, b))).drawingActions(true)
        assertFalse(fresh.undo || fresh.redo || fresh.finish)
    }
}
