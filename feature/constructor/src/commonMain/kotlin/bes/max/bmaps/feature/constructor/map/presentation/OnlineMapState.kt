/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation

import bes.max.bmaps.core.mapengine.MapWindow
import kotlinx.collections.immutable.*
import org.jetbrains.compose.resources.StringResource

data class OnlineMapState(
    val choices: ImmutableList<MapChoice> = persistentListOf(),
    val selected: MapChoice? = null,
    val session: OnlineMapSession? = null,
    val fixture: Boolean = false,
    val loading: Boolean = true,
    val sourceMenuExpanded: Boolean = false,
    val linkError: Boolean = false,
    val visibleWindow: MapWindow? = null,
    val rotation: Double = 0.0,
    val error: StringResource? = null,
) {
    internal val source: MapSourceUi? get() = selected?.display

    internal fun sourceOptions() = choices.map { it.display }.toImmutableList()

    internal fun layerOptions() = choices.filterNot { it.style.content.isBasicVector }
        .map { it.display }.toImmutableList()

    internal fun choice(source: MapSourceUi): MapChoice? = choices.firstOrNull {
        it.provider.id.value == source.providerId && it.style.id.value == source.styleId
    }
}
