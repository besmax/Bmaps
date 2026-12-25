/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Immutable
internal data class TrackStartDraft(
    val loading: Boolean = false,
    val options: ImmutableList<TrackStartSelection> = persistentListOf(),
    val index: Int = 0,
    val lastHitOnMiss: TrackStartSelection? = null,
) {
    val selection get() = options.getOrNull(index)
}
