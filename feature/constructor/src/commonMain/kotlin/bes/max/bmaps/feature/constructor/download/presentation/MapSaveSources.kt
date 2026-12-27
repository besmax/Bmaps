/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.download.presentation

import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.feature.constructor.map.presentation.MapChoice
import kotlinx.collections.immutable.toImmutableList

internal class MapSaveSources(
    val area: BoundingBox,
    val root: MapChoice?,
    restored: List<AdditionalLayer>,
) {
    private val choices = restored.associateTo(mutableMapOf()) { it.id to it.choice }

    fun attach(layer: AdditionalLayer) {
        choices[layer.id] = layer.choice
    }

    fun remove(id: String) {
        choices.remove(id)
    }

    fun snapshot(state: MapSaveSettingsState) = MapSaveSettings(
        name = state.name.trim(),
        bounds = area,
        levels = state.selectedLevels,
        layers = state.layers.map { AdditionalLayer(it.id, choices.getValue(it.id), it.visible) }.toImmutableList(),
        rootVisible = state.rootVisible,
        elevationDataset = state.elevationDataset,
        sizeEstimate = state.estimate?.snapshot(),
    )
}
