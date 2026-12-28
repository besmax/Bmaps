/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.datastore.CoordinateFormat
import bes.max.bmaps.core.mapengine.CoordinateSystemId
import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.core.mapengine.ProjectedCoordinate
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import org.jetbrains.compose.resources.StringResource

internal data class CalloutLocationState(
    val packageId: PackageId? = null,
    val coordinate: GeographicCoordinate? = null,
    val elevationMeters: Double? = null,
    val displayCoordinate: ProjectedCoordinate? = null,
    val coordinateError: StringResource? = null,
    val format: CoordinateFormat = CoordinateFormat.DECIMAL_DEGREES,
)
