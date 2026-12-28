/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.download.presentation

import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.domain.mapbuilder.download.BuildEstimate
import bes.max.bmaps.domain.providers.ElevationDataset

data class MapSaveSettings(
    val name: String,
    val bounds: BoundingBox,
    val levels: Set<Int>,
    val layers: List<AdditionalLayer> = emptyList(),
    val rootVisible: Boolean = true,
    val elevationDataset: ElevationDataset = ElevationDataset.NONE,
    val sizeEstimate: BuildEstimate? = null,
)
