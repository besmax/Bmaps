/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.core.datastore.CoordinateFormat
import bes.max.bmaps.core.mapengine.CoordinateSystemId
import bes.max.bmaps.core.mapengine.ProjectedCoordinate
import bes.max.bmaps.domain.mapbuilder.elevation.PackageElevation
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.StringResource

@Immutable
internal data class PositionReadout(
    val coordinates: Label,
    val axes: Pair<Label, Label>?,
    val elevation: Label?,
    val entry: Entry?,
) {
    val calculating: Boolean get() = coordinates.resource == Res.string.position_coordinates_calculating

    @Immutable
    data class Label(val resource: StringResource, val value: String? = null)

    @Immutable
    data class Entry(
        val system: CoordinateSystemId,
        val format: CoordinateFormat,
        val initial: ProjectedCoordinate?,
    )
}

internal fun MapPositionState.readout(): PositionReadout {
    val entry = preferences?.let { settings ->
        val system = CoordinateSystemId(settings.defaultCoordinateSystem)
        PositionReadout.Entry(system, settings.coordinateFormat, displayCoordinate?.takeIf { it.coordinateSystem == system })
    }
    val point = displayCoordinate
    val values = if (point != null && entry != null && coordinateError == null && !preferenceError) {
        formatCoordinateAxes(point, entry.format)
    } else null
    val projected = point?.coordinateSystem == CoordinateSystemId.WebMercator
    val label = when {
        coordinateError != null -> PositionReadout.Label(coordinateError)
        preferenceError -> PositionReadout.Label(Res.string.position_preferences_unavailable)
        point == null -> PositionReadout.Label(Res.string.position_coordinates_calculating)
        values == null -> PositionReadout.Label(Res.string.position_coordinates_unsupported)
        else -> PositionReadout.Label(Res.string.position_latitude_longitude, values.coordinateText(projected))
    }
    val axes = values?.let { (first, second) ->
        PositionReadout.Label(if (projected) Res.string.position_x else Res.string.position_latitude, first) to
            PositionReadout.Label(if (projected) Res.string.position_y else Res.string.position_longitude, second)
    }
    val height = if (point == null && coordinateError == null && !preferenceError) null else elevationLabel()
    return PositionReadout(label, axes, height, entry)
}

private fun MapPositionState.elevationLabel(): PositionReadout.Label? {
    if (error != null) return PositionReadout.Label(error)
    if (sampling) return PositionReadout.Label(Res.string.position_elevation_loading)
    return when (val sample = elevation) {
        is PackageElevation.Value -> PositionReadout.Label(Res.string.position_elevation_value, fixedDecimal(sample.meters, 1))
        PackageElevation.NoData -> PositionReadout.Label(Res.string.position_elevation_no_data)
        PackageElevation.OutsideCoverage -> PositionReadout.Label(Res.string.position_elevation_outside)
        PackageElevation.Unsupported -> PositionReadout.Label(Res.string.position_elevation_unsupported)
        PackageElevation.Unavailable -> PositionReadout.Label(Res.string.position_elevation_unavailable)
        PackageElevation.Missing -> null
    }
}
