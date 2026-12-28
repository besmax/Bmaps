/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.selection.presentation

import bes.max.bmaps.core.mapengine.*

internal data class SelectionProjection(val window: MapWindow, val rotation: Double) {
    fun bounds(frame: SelectionRectangle) = window.selectionBounds(frame, rotation)
}

internal fun MapWindow.selectionBounds(frame: SelectionRectangle, rotation: Double = 0.0): BoundingBox? {
    if (rotation != 0.0) {
        if (frame.left >= frame.right || frame.top >= frame.bottom) return null
        val radians = rotation * kotlin.math.PI / 180
        val c = kotlin.math.cos(radians)
        val s = kotlin.math.sin(radians)
        val corners = listOf(frame.left, frame.right).flatMap { x ->
            listOf(frame.top, frame.bottom).map { y ->
                val dx = (x - .5) * (right - left)
                val dy = (y - .5) * (bottom - top)
                MapPoint((left + right) / 2 + c*dx + s*dy, (top + bottom) / 2 - s*dx + c*dy)
            }
        }
        val bounds = MapWindow(corners.minOf { it.x }, corners.minOf { it.y },
            corners.maxOf { it.x }, corners.maxOf { it.y })
        return bounds.selectionBounds(SelectionRectangle(0f, 0f, 1f, 1f))
    }
    val west = (left + (right - left) * frame.left).coerceAtLeast(0.0)
    val east = (left + (right - left) * frame.right).coerceAtMost(1.0)
    val north = (top + (bottom - top) * frame.top).coerceAtLeast(0.0)
    val south = (top + (bottom - top) * frame.bottom).coerceAtMost(1.0)
    if (west >= east || north >= south) return null
    val nw = WebMercator.geographic(MapPoint(west, north)) ?: return null
    val se = WebMercator.geographic(MapPoint(east, south)) ?: return null
    return BoundingBox(nw.longitude, se.latitude, se.longitude, nw.latitude)
}
