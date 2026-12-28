/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.*

internal data class AnnotationObjectUiState(
    val calloutOpen: Boolean = false,
    val calloutCoordinate: GeographicCoordinate? = null,
    val moving: Boolean = false,
    val invalidMove: Boolean = false,
    val deleteConfirmation: Boolean = false,
)
