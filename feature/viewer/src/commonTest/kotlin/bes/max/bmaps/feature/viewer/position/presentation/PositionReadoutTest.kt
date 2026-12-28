/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.presentation

import bes.max.bmaps.core.datastore.UserPreferences
import bes.max.bmaps.core.mapengine.CoordinateSystemId
import bes.max.bmaps.core.mapengine.ProjectedCoordinate
import bes.max.bmaps.domain.mapbuilder.elevation.PackageElevation
import bmaps.feature.viewer.generated.resources.*
import kotlin.test.*

class PositionReadoutTest {
    private val point = MapPositionState(
        displayCoordinate = ProjectedCoordinate(32.0, 51.0, CoordinateSystemId.Wgs84),
        preferences = UserPreferences(),
    )

    @Test
    fun calculationShowsOnePlaceholderAndNoHeight() {
        val readout = MapPositionState(sampling = true).readout()
        assertTrue(readout.calculating)
        assertEquals(Res.string.position_coordinates_calculating, readout.coordinates.resource)
        assertNull(readout.elevation)
        assertNull(readout.axes)
    }

    @Test
    fun geographicCoordinatesKeepLatitudeFirstAndRoundHeight() {
        val readout = point.copy(elevation = PackageElevation.Value(27.29, "source")).readout()
        val axes = assertNotNull(readout.axes)
        assertEquals(Res.string.position_latitude, axes.first.resource)
        assertEquals("51.000000°", axes.first.value)
        assertEquals("32.000000°", axes.second.value)
        assertEquals("27.3", readout.elevation?.value)
        assertEquals("51.000000°  32.000000°", readout.coordinates.value)
    }

    @Test
    fun mercatorUsesProjectedAxesAndOmitsMissingHeight() {
        val readout = point.copy(
            displayCoordinate = ProjectedCoordinate(12.5, 65.1, CoordinateSystemId.WebMercator),
        ).readout()
        val axes = assertNotNull(readout.axes)
        assertEquals(Res.string.position_x, axes.first.resource)
        assertEquals(Res.string.position_y, axes.second.resource)
        assertEquals("X 12.5 · Y 65.1 m", readout.coordinates.value)
        assertNull(readout.elevation)
    }

    @Test
    fun errorsTakePrecedenceOverCoordinatesAndSampling() {
        val readout = point.copy(
            coordinateError = Res.string.position_transform_failed,
            error = Res.string.viewer_close_error,
            sampling = true,
        ).readout()
        assertEquals(Res.string.position_transform_failed, readout.coordinates.resource)
        assertNull(readout.axes)
        assertEquals(Res.string.viewer_close_error, readout.elevation?.resource)
    }

    @Test
    fun missingPreferencesDoNotMaskNoData() {
        val readout = MapPositionState(preferenceError = true, elevation = PackageElevation.NoData).readout()
        assertFalse(readout.calculating)
        assertEquals(Res.string.position_preferences_unavailable, readout.coordinates.resource)
        assertEquals(Res.string.position_elevation_no_data, readout.elevation?.resource)
    }
}
