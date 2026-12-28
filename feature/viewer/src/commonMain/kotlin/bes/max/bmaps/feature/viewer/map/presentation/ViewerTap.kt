/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationHit

internal sealed interface ViewerTap {
    data object PickStart : ViewerTap
    data class Route(val id: String) : ViewerTap
    data class Recording(val id: String) : ViewerTap
    data class Annotation(val hit: AnnotationHit) : ViewerTap
}

internal fun viewerTap(
    id: String,
    hit: AnnotationHit?,
    picking: Boolean,
    immersive: Boolean,
    centerMode: Boolean,
): ViewerTap? = when {
    picking -> ViewerTap.PickStart
    immersive || (centerMode && hit !is AnnotationHit.Vertex) -> null
    id.startsWith("track:object-route:") -> ViewerTap.Route(id.removePrefix("track:object-route:").substringBefore('~'))
    id.startsWith("track:recorded:") -> ViewerTap.Recording(id)
    hit != null -> ViewerTap.Annotation(hit)
    else -> null
}
