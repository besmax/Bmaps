/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.download.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.domain.providers.ElevationDataset
import kotlinx.collections.immutable.*
import org.jetbrains.compose.resources.StringResource

@Immutable
data class MapSaveSettingsState(
    val name: String = "",
    val availableLevels: ImmutableList<Int> = persistentListOf(),
    val selectedLevels: ImmutableSet<Int> = persistentSetOf(),
    val estimate: SaveEstimateUi? = null,
    val error: StringResource? = null,
    val layers: PersistentList<SaveLayerUi> = persistentListOf(),
    val root: SaveSourceUi? = null,
    val rootVisible: Boolean = true,
    val vector: Boolean = false,
    val addingLayer: Boolean = false,
    val estimating: Boolean = false,
    val elevationDataset: ElevationDataset = ElevationDataset.NONE,
) {
    val canAddLayer: Boolean get() = layers.size < 31 && !vector
}
