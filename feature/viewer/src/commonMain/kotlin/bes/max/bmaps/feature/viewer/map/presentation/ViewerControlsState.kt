/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorState

@Immutable
internal data class ViewerControlsState(
    val layersVisible: Boolean,
    val layersEnabled: Boolean,
    val locationEnabled: Boolean,
    val hasAttribution: Boolean,
)

internal val ViewerState.controls: ViewerControlsState
    get() = ViewerControlsState(
        layersVisible = !vectorOnly,
        layersEnabled = !vectorOnly && manifest != null && error == null,
        locationEnabled = (vectorOnly || manifest != null) && error == null,
        hasAttribution = manifest?.layers.orEmpty().any { it.attribution.isNotEmpty() },
    )

internal fun ViewerState.acceptsLongPress(editor: AnnotationEditorState, picking: Boolean, navigating: Boolean): Boolean =
    !picking && !navigating && !immersive && (manifest != null || vectorOnly) &&
        error == null && !editor.busy && editor.draft == null
