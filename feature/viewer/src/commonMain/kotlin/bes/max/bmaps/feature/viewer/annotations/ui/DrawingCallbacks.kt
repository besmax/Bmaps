/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.ui

import bes.max.bmaps.core.mapengine.GeographicCoordinate

internal class DrawingCallbacks(
    val addPoint: (GeographicCoordinate) -> Unit,
    val manualPoint: (GeographicCoordinate?) -> Unit,
    val markerProperties: (GeographicCoordinate) -> Unit,
    val placeMarker: (GeographicCoordinate) -> Unit,
    val save: () -> Unit,
    val requestDiscard: () -> Unit,
    val centerMode: (Boolean) -> Unit,
    val undo: () -> Unit,
    val redo: () -> Unit,
    val properties: (Boolean) -> Unit,
)
