/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.elevation.presentation

import bes.max.bmaps.domain.mapbuilder.elevation.relief.ElevationPalette
import org.jetbrains.compose.resources.StringResource

data class ElevationReliefDialogState(
    val palette: ElevationPalette = ElevationPalette.GREEN,
    val minimumColor: Double = 0.0,
    val maximumColor: Double = 1.0,
    val automatic: Boolean = true,
    val minimum: String = "",
    val maximum: String = "",
    val submitting: Boolean = false,
    val error: StringResource? = null,
)
