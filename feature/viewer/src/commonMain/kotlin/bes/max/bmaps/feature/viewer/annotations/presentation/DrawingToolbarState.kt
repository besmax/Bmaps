/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationValidation
import kotlin.math.*

@Immutable
internal data class DrawingActions(
    val undo: Boolean,
    val redo: Boolean,
    val finish: Boolean,
    val addCenter: Boolean,
)

internal fun AnnotationEditorState.drawingActions(centerAvailable: Boolean): DrawingActions {
    val active = !busy && draft != null
    val hasSpace = replacingVertex != null || (draft?.coordinates?.size ?: 0) < AnnotationValidation.MAX_VERTICES
    return DrawingActions(
        undo = active && history.isNotEmpty(),
        redo = active && redoHistory.isNotEmpty(),
        finish = active && draft?.enoughPoints == true,
        addCenter = active && centerMode && centerAvailable && hasSpace,
    )
}

private val Annotation.enoughPoints: Boolean
    get() = coordinates.size >= when (kind) {
        AnnotationKind.LINE -> 2
        AnnotationKind.POLYGON -> 3
        AnnotationKind.MARKER -> 1
    }

@Immutable
internal data class DrawingMeasurement(
    val meters: Double,
    val squareMeters: Double?,
    val enoughPoints: Boolean,
)

private const val EARTH_RADIUS = 6_371_008.8
private const val RADIANS = PI / 180

internal fun Annotation.drawingMeasurement(): DrawingMeasurement {
    val closed = kind == AnnotationKind.POLYGON && enoughPoints
    var length = 0.0
    var area = 0.0
    for (index in 1 until coordinates.size) {
        val a = coordinates[index - 1]
        val b = coordinates[index]
        length += a.distanceTo(b)
        if (closed && index >= 2) area += triangleArea(coordinates.first(), a, b)
    }
    if (closed) length += coordinates.last().distanceTo(coordinates.first())
    val steradians = abs(area) % (4 * PI)
    return DrawingMeasurement(
        meters = length,
        squareMeters = if (closed) min(steradians, 4 * PI - steradians) * EARTH_RADIUS * EARTH_RADIUS else null,
        enoughPoints = enoughPoints,
    )
}

private fun GeographicCoordinate.distanceTo(other: GeographicCoordinate): Double {
    val lat = sin((other.latitude - latitude) * RADIANS / 2)
    val lon = sin((other.longitude - longitude) * RADIANS / 2)
    val haversine = lat * lat + cos(latitude * RADIANS) * cos(other.latitude * RADIANS) * lon * lon
    return 2 * EARTH_RADIUS * asin(sqrt(haversine.coerceIn(0.0, 1.0)))
}

// Signed spherical excess of a fan triangle, using the first point's meridian as zero.
private fun triangleArea(origin: GeographicCoordinate, a: GeographicCoordinate, b: GeographicCoordinate): Double {
    val lat = origin.latitude * RADIANS
    val latA = a.latitude * RADIANS
    val latB = b.latitude * RADIANS
    val lonA = (a.longitude - origin.longitude) * RADIANS
    val lonB = (b.longitude - origin.longitude) * RADIANS
    val xA = cos(latA) * cos(lonA)
    val yA = cos(latA) * sin(lonA)
    val xB = cos(latB) * cos(lonB)
    val yB = cos(latB) * sin(lonB)
    val determinant = cos(lat) * (yA * sin(latB) - yB * sin(latA)) + sin(lat) * (xA * yB - xB * yA)
    val dotSum = cos(lat) * (xA + xB) + sin(lat) * (sin(latA) + sin(latB)) +
        xA * xB + yA * yB + sin(latA) * sin(latB)
    return 2 * atan2(determinant, 1 + dotSum)
}
