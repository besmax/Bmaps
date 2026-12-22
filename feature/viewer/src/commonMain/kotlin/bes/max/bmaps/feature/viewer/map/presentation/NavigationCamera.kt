/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.camera.screenPosition
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun MapCameraSnapshot?.screenCourse(course: Float?): Float? =
    course?.let { it + (this?.viewport?.rotation?.toFloat() ?: 0f) }

internal fun MapCameraSnapshot.followCenter(point: MapPoint, force: Boolean): MapPoint? {
    val width = visibleWindow.right - visibleWindow.left
    val height = visibleWindow.bottom - visibleWindow.top
    if (width <= 0 || height <= 0 || layout.width <= 0 || layout.height <= 0) return null
    val pixel = screenPosition(point)
    if (!force && pixel.x / layout.width in 0.3f..0.7f && pixel.y / layout.height in 0.25f..0.6f) return null
    // Offset the camera downward on screen so the navigator stays above the center.
    val angle = viewport.rotation * PI / 180
    val dx = sin(angle) * .08 * layout.height * width / layout.width
    val dy = cos(angle) * .08 * height
    return MapPoint((point.x + dx).coerceIn(0.0, 1.0), (point.y + dy).coerceIn(0.0, 1.0))
}

internal fun MapCameraSnapshot.fitRoute(points: List<MapPoint>): MapViewport {
    val left = points.minOf { it.x }
    val right = points.maxOf { it.x }
    val top = points.minOf { it.y }
    val bottom = points.maxOf { it.y }
    val width = (right - left).coerceAtLeast(1e-6) * layout.width / (visibleWindow.right - visibleWindow.left)
    val height = (bottom - top).coerceAtLeast(1e-6) * layout.height / (visibleWindow.bottom - visibleWindow.top)
    val angle = viewport.rotation * PI / 180
    val c = kotlin.math.abs(cos(angle))
    val s = kotlin.math.abs(sin(angle))
    val factor = minOf(layout.width / (width * c + height * s), layout.height / (width * s + height * c))
    return viewport.copy(
        center = MapPoint((left + right) / 2, (top + bottom) / 2),
        scale = (viewport.scale * factor * .8).coerceIn(minScale, maxScale),
    )
}
