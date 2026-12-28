/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind

internal data class AnnotationLayerState(
    val kind: AnnotationKind,
    val visible: Boolean = true,
    val objectStates: Map<String, AnnotationObjectUiState> = emptyMap(),
)
