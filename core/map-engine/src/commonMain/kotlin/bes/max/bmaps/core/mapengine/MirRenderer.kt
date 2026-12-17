/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

internal fun useMir(debug: Boolean, requested: Boolean) = debug && requested

internal fun mirCamera(
    session: Long,
    generation: Int,
    config: RasterMapConfig,
    layout: IntSize,
    requested: MapViewport,
): MapCameraSnapshot {
    val pyramid = config.pyramid
    val unit = pyramid.tileSize * 2.0.pow(pyramid.levels.max - pyramid.levels.min)
    val width = unit * pyramid.columns
    val height = unit * pyramid.rows
    val fit = min(layout.width / width, layout.height / height)
    val limit = config.maxScale ?: max(config.minScale, 2.0 / fit)
    val viewport = requested.copy(scale = requested.scale.coerceIn(config.minScale, limit))
    val halfWidth = layout.width / (2 * width * fit * viewport.scale)
    val halfHeight = layout.height / (2 * height * fit * viewport.scale)
    val center = viewport.center
    val window = MapWindow(
        center.x - halfWidth, center.y - halfHeight, center.x + halfWidth, center.y + halfHeight,
    )
    return MapCameraSnapshot(session, pyramid, viewport, window, layout, fit, limit,
        config.minScale, config.interactions.zoom, generation)
}

internal fun MapCameraSnapshot.point(x: Double, y: Double): MapPoint? {
    if (x < 0 || y < 0 || x >= layout.width || y >= layout.height) return null
    return with(visibleWindow) {
        MapPoint(left + (right-left) * x / layout.width, top + (bottom-top) * y / layout.height)
            .takeIf { it.isValid }
    }
}

internal fun MirGraphicsFrame.reproject(previous: MapWindow, next: MapWindow): MirGraphicsFrame {
    fun axis(pixel: Float, size: Int, low: Double, high: Double, start: Double, end: Double): Float =
        (((low - start) * size + pixel * (high - low)) / (end - start)).toFloat()

    return copy(draws = draws.mapNotNull { draw ->
        val xy = FloatArray(8) { i ->
            if (i % 2 == 0) axis(draw.xy[i], width, previous.left, previous.right, next.left, next.right)
            else axis(draw.xy[i], height, previous.top, previous.bottom, next.top, next.bottom)
        }
        draw.copy(xy = xy).takeIf { xy.all(Float::isFinite) }
    })
}
