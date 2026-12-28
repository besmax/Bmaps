/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.domain.activity.model.ActivityRoute
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Immutable
internal data class TrackStartSelection(
    val pick: TrackStartPick,
    val section: ImmutableList<TrackLine>,
) {
    val distance = trackNumber(pick.distance / 1000, 2)
}

internal fun ActivityRoute.startSelection(pick: TrackStartPick): TrackStartSelection {
    val vertices = segments[pick.segment].vertices
    fun point(index: Int): TrackCoordinate {
        val coordinate = vertices[index].coordinate
        return TrackCoordinate(coordinate.latitude, coordinate.longitude)
    }
    val line = TrackLine("selected", persistentListOf(point(pick.edge), point(pick.edge + 1)))
    return TrackStartSelection(pick, persistentListOf(line))
}
