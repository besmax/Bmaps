/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.download.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.domain.mapbuilder.download.BuildEstimate

@Immutable
data class SaveEstimateUi(
    val tileCount: Long,
    val estimatedPackageBytes: Long?,
    val estimatedLargestLayerBytes: Long?,
) {
    internal fun snapshot() = BuildEstimate(tileCount, estimatedPackageBytes, estimatedLargestLayerBytes)
}

internal fun BuildEstimate.displayEstimate() = SaveEstimateUi(tileCount, estimatedPackageBytes, estimatedLargestLayerBytes)
