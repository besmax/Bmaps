/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor

internal fun MirLabPlayback.select(id: Int): MirLabPlayback {
    val next = id.takeUnless { selectedId == it }
    return copy(selectedId = next, expandedId = next)
}

internal fun MirLabPlayback.dismissSelection() = copy(selectedId = null, expandedId = null)

internal fun MapMarker.withSelection(selection: MirLabPlayback): MapMarker =
    if (selection.expandedId?.toString() == id) copy(
        gpu = false, icon = if (icon == "pin") "hybrid" else icon, artwork = null, zIndex = 100f,
        anchor = MapMarkerAnchor.BOTTOM_CENTER,
    ) else this
