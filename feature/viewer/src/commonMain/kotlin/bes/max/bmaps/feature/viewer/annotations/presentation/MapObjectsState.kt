/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.feature.viewer.activity.presentation.TrackLine
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.compose.resources.StringResource

@Immutable
internal data class MapObjectsState(
    val hasPackage: Boolean = false,
    val catalogRoutes: ImmutableList<MapRouteItem> = persistentListOf(),
    val routes: ImmutableList<MapRouteItem> = persistentListOf(),
    val nextId: String? = null,
    val loading: Boolean = false,
    val routeError: StringResource? = null,
    val mapLines: ImmutableList<TrackLine> = persistentListOf(),
    val selection: MapRouteSelection? = null,
    val fitSelection: Boolean = false,
    val callout: Boolean = false,
    val importOpen: Boolean = false,
    val text: String = "",
    val busy: Boolean = false,
    val routeCount: Int = 0,
    val objectCount: Int = 0,
    val pointCount: Int = 0,
    val partial: Boolean = false,
    val error: StringResource? = null,
    val editingRoute: Boolean = false,
    val deletingRoute: Boolean = false,
    val routeName: String = "",
    val routeDescription: String = "",
    val routeActionError: StringResource? = null,
) {
    val more: Boolean get() = nextId != null
    val prepared: Boolean get() = routeCount > 0 || objectCount > 0
}
