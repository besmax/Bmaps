/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.camera

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs

fun MapCameraSnapshot.screenPosition(point: MapPoint): Offset = mirScreenPosition(this, point)

fun MapCameraSnapshot.mapPosition(pixel: Offset): MapPoint? = mirTapPosition(this, pixel)

/** Axis-aligned extent of the rotated viewport in map coordinates, used for candidate queries. */
val MapCameraSnapshot.coverageWindow: MapWindow
    get() {
        val window = visibleWindow
        perspective?.let { view ->
            val corner = view.ground(bes.max.mir.ScenePoint(0.0, 0.0)) ?: return window
            val rotation = MirGestureRotation(viewport.rotation)
            val cx = layout.width*.5
            val cy = layout.height*.5
            val dx = cx-corner.x
            val dy = cy-corner.y
            val halfX = (abs(rotation.c)*dx + abs(rotation.s)*dy)*(window.right-window.left)/layout.width
            val halfY = (abs(rotation.s)*dx + abs(rotation.c)*dy)*(window.bottom-window.top)/layout.height
            val center = viewport.center
            return MapWindow(center.x-halfX, center.y-halfY, center.x+halfX, center.y+halfY)
        }
        if (viewport.rotation == 0.0 || layout.width <= 0 || layout.height <= 0) return window
        val rotation = MirGestureRotation(viewport.rotation)
        val c = abs(rotation.c)
        val s = abs(rotation.s)
        val halfX = (window.right - window.left) * (c + s * layout.height / layout.width) / 2
        val halfY = (window.bottom - window.top) * (c + s * layout.width / layout.height) / 2
        val center = viewport.center
        return MapWindow(center.x - halfX, center.y - halfY, center.x + halfX, center.y + halfY)
    }

internal fun mirScreenPosition(camera: MapCameraSnapshot, point: MapPoint): Offset {
    val hit = camera.projection?.project(point.x, point.y, camera.surfaceHeight(point)) ?: return Offset(-1e7f, -1e7f)
    return Offset(hit.x.toFloat(), hit.y.toFloat())
}

internal fun mirTapPosition(camera: MapCameraSnapshot, pixel: Offset): MapPoint? {
    val window = camera.visibleWindow
    if (window.right <= window.left || window.bottom <= window.top) return null
    return camera.point(pixel.x.toDouble(), pixel.y.toDouble())
}

internal fun MapCameraSnapshot.point(x: Double, y: Double): MapPoint? {
    if (x < 0 || y < 0 || x >= layout.width || y >= layout.height) return null
    return contentPoint(x,y)
}

internal fun MapCameraSnapshot.contentPoint(x: Double, y: Double): MapPoint? {
    if (x == layout.width / 2.0 && y == layout.height / 2.0) return viewport.center.takeIf { it in pyramid.content }
    val world = projection?.ground(x, y) ?: return null
    return MapPoint(world.x, world.y).takeIf { it in pyramid.content }
}
