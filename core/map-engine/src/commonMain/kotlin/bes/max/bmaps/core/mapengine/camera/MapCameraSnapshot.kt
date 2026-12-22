/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.camera

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import androidx.compose.ui.unit.IntSize

/** Latest measured camera state. All scales are relative to the renderer fit scale. */
data class MapCameraSnapshot(
    val session: Long,
    val pyramid: TilePyramid,
    val viewport: MapViewport,
    val visibleWindow: MapWindow,
    val layout: IntSize,
    val fitScale: Double,
    val maxScale: Double,
    val minScale: Double = 1.0,
    val zoomEnabled: Boolean = true,
    val generation: Int = 0,
    val vectorEconomy: Boolean = false,
    val vectorNight: Boolean = false,
    val vectorPath: MapVectorPath = MapVectorPath.Cpu,
    val vectorInspection: Boolean = false,
    val pitch: Int = 0,
    val elevatedSurface: Boolean = false,
    val terrain: FieldTerrain? = null,
) {
    internal val perspective = if ((pitch > 0 || terrain != null) && layout.width > 0 && layout.height > 0)
        bes.max.mir.graphics.PerspectiveView(layout.width, layout.height, pitch) else null

    internal val projection = with(visibleWindow) {
        if (layout.width <= 0 || layout.height <= 0 || !(right - left).isFinite() || !(bottom - top).isFinite() ||
            right <= left || bottom <= top || !viewport.rotation.isFinite()) null
        else bes.max.mir.graphics.OverlayProjection(layout.width, layout.height, left, top, right, bottom,
            viewport.rotation, perspective)
    }
}

internal fun cameraDestination(snapshot: MapCameraSnapshot, viewport: MapViewport): MapViewport? {
    if (!viewport.rotation.isFinite() || !snapshot.zoomEnabled || !viewport.center.isValid || !viewport.scale.isFinite() || viewport.scale <= 0) return null
    return viewport.copy(scale = viewport.scale.coerceIn(snapshot.minScale, snapshot.maxScale))
}

internal fun MapCameraSnapshot.surfaceHeight(point: MapPoint): Double {
    val field = terrain ?: return 0.0
    val area = field.bounds
    val width = (area.right-area.left)*layout.width/(visibleWindow.right-visibleWindow.left)
    return field.elevation((point.x-area.left)/(area.right-area.left), (point.y-area.top)/(area.bottom-area.top)) *
        field.verticalScale(width, layout.height)
}
