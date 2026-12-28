/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.camera.MapController
import bes.max.bmaps.core.mapengine.integration.MapRenderer
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationHit

internal class ViewerGestureActions(
    val currentMap: (MapRenderer, Int?) -> Boolean,
    val toggleImmersive: () -> Unit,
    val cancelLocationMove: () -> Unit,
    val cancelExpansion: () -> Unit,
    val dismissSelection: () -> Unit,
    val clearManualPoint: () -> Unit,
    val openPanel: () -> Unit,
    val chooseObject: (GeographicCoordinate) -> Unit,
    val clickOverlay: (AnnotationHit, MapPoint, MapController) -> Unit,
)
