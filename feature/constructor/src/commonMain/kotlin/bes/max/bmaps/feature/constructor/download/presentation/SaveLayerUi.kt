/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.download.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.feature.constructor.map.presentation.MapChoice

@Immutable
data class SaveLayerUi(val id: String, val source: SaveSourceUi, val visible: Boolean)

internal fun MapChoice.displayLayer(id: String, visible: Boolean) = SaveLayerUi(id, displaySource(), visible)
