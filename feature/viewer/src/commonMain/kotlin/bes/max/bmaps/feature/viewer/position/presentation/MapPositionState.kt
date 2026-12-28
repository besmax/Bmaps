/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.presentation

import bes.max.bmaps.core.datastore.UserPreferences
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.elevation.PackageElevation
import org.jetbrains.compose.resources.StringResource

data class MapPositionState(
    val coordinate: GeographicCoordinate? = null,
    val displayCoordinate: ProjectedCoordinate? = null,
    val coordinateOperation: CoordinateOperation? = null,
    val coordinateError: StringResource? = null,
    val preferences: UserPreferences? = null,
    val preferenceError: Boolean = false,
    val elevation: PackageElevation = PackageElevation.Missing,
    val sampling: Boolean = false,
    val error: StringResource? = null,
)
