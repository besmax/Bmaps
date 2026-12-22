/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.StringResource

@Immutable
internal data class MapObjectCalloutDisplay(
    val id: String,
    val name: String,
    val description: String,
    val fallbackTitle: StringResource,
    val marker: Boolean = false,
)

internal fun Annotation.calloutDisplay() = MapObjectCalloutDisplay(id, name, description, when (kind) {
    AnnotationKind.MARKER -> Res.string.annotations_markers
    AnnotationKind.LINE -> Res.string.annotations_lines
    AnnotationKind.POLYGON -> Res.string.annotations_polygons
}, kind == AnnotationKind.MARKER)

internal fun MapCameraSnapshot.calloutAnchor(position: MapPoint): Offset? {
    if (layout.width <= 0 || layout.height <= 0 || visibleWindow.right <= visibleWindow.left ||
        visibleWindow.bottom <= visibleWindow.top) return null
    return screenPosition(position).takeIf { it.x.isFinite() && it.y.isFinite() }
}
