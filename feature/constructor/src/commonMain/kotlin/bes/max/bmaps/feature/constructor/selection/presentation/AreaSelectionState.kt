/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.selection.presentation

import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.feature.constructor.download.presentation.MapSaveSettings
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf

data class AreaSelectionState(
    val selecting: Boolean = false,
    val frame: SelectionRectangle? = null,
    val points: PersistentList<MapPoint> = persistentListOf(),
    val bounds: BoundingBox? = null,
    val acceptedBounds: BoundingBox? = null,
    val settings: MapSaveSettings? = null,
) {
    val drawing: Boolean get() = points.isNotEmpty()
    val canAccept: Boolean get() = selecting && bounds != null

    internal fun clearDraft(selecting: Boolean) = copy(
        selecting = selecting, frame = null, points = persistentListOf(), bounds = null
    )
}
