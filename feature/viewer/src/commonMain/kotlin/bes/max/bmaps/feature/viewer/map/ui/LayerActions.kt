/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.domain.mapbuilder.model.LayerId

internal class LayerActions(
    val dismissLayers: () -> Unit,
    val showReliefSettings: () -> Unit,
    val selectRegion: (Int) -> Unit,
    val saveLayers: () -> Unit,
    val selectLevel: (Int?) -> Unit,
    val layerAppearance: (LayerId, Boolean, Double) -> Unit,
    val previewLayers: () -> Unit,
    val moveLayer: (LayerId, Int) -> Unit,
)
