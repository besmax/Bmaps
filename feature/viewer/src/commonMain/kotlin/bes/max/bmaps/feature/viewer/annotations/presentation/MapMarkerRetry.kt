/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.domain.mapbuilder.annotations.Annotation

internal class MapMarkerRetry(
    val markers: List<Annotation>,
    val selectedRouteId: String?,
    private val routeCount: Int,
    private val pointCount: Int,
) {
    fun summary(state: MapObjectsState) = state.copy(
        importOpen = true,
        partial = true,
        routeCount = routeCount,
        objectCount = markers.size,
        pointCount = pointCount,
    )
}
