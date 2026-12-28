/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.domain.activity.model.RouteVertex
import bes.max.bmaps.domain.activity.route.ActivityRouteAdapter
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationValidation
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class TrackAnnotationPreview(
    private val scope: CoroutineScope,
    private val mutableState: MutableStateFlow<TrackState>,
) {
    private var annotationPreviewJob: Job? = null

    fun inspectAnnotation(annotation: Annotation?) {
        annotationPreviewJob?.cancel()
        mutableState.update {
            it.copy(
                selectedAnnotationId = annotation?.id,
                selectedAnnotationLength = null
            )
        }
        if (annotation?.kind != AnnotationKind.LINE || AnnotationValidation.error(annotation) != null) return
        annotationPreviewJob = scope.launch {
            val length = withContext(Dispatchers.Default) {
                val route = ActivityRouteAdapter.line(
                    "preview",
                    annotation.name,
                    annotation.coordinates.map { RouteVertex(it) })
                trackNumber(trackLength(route) / 1000)
            }
            mutableState.update { it.copy(selectedAnnotationLength = length) }
        }
    }
}
