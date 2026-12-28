/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.feature.viewer.activity.presentation.TrackCoordinate
import bes.max.bmaps.feature.viewer.activity.presentation.TrackLine
import kotlinx.collections.immutable.ImmutableList

@Immutable
internal data class MapRouteSelection(
    val id: String,
    val name: String,
    val length: String,
    val lines: ImmutableList<TrackLine>,
    val display: MapObjectCalloutDisplay,
    val coordinate: TrackCoordinate,
    val elevationMeters: Double?,
    val revision: Long,
)
