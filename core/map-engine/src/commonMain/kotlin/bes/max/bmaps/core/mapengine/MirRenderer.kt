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
    val minimum = pyramid.contentBounds?.let {
        val fitContent = min(layout.width / (width * (it.right - it.left)), layout.height / (height * (it.bottom - it.top)))
        (fitContent / fit).coerceIn(config.minScale, limit)
    } ?: config.minScale
    val viewport = requested.copy(scale = requested.scale.coerceIn(minimum, limit))
    val halfWidth = layout.width / (2 * width * fit * viewport.scale)
    val halfHeight = layout.height / (2 * height * fit * viewport.scale)
    val center = viewport.center
    val window = MapWindow(
        center.x - halfWidth, center.y - halfHeight, center.x + halfWidth, center.y + halfHeight,
    )
    return MapCameraSnapshot(session, pyramid, viewport, window, layout, fit, limit,
        minimum, config.interactions.zoom, generation)
}

internal fun MapCameraSnapshot.point(x: Double, y: Double): MapPoint? {
    if (x < 0 || y < 0 || x >= layout.width || y >= layout.height) return null
    return contentPoint(x,y)
}

internal fun MapCameraSnapshot.contentPoint(x: Double, y: Double): MapPoint? {
    if (x == layout.width / 2.0 && y == layout.height / 2.0) return viewport.center.takeIf { it in pyramid.content }
    val rotation = MirGestureRotation(viewport.rotation)
    val cx = layout.width / 2.0
    val cy = layout.height / 2.0
    val px = cx + rotation.inverseX(x - cx, y - cy)
    val py = cy + rotation.inverseY(x - cx, y - cy)
    return with(visibleWindow) {
        MapPoint(left + (right-left) * px / layout.width, top + (bottom-top) * py / layout.height)
            .takeIf { it in pyramid.content }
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

private fun MirTileFrame.changedGrid(next: MirTileFrame): Boolean {
    if (next.frame.draws.isEmpty()) return next.pending
    if (camera.vectorNight != next.camera.vectorNight) return true
    fun MirTileFrame.span(): Double {
        val xy = frame.draws.first().xy
        return (xy[2] - xy[0]) * (camera.visibleWindow.right - camera.visibleWindow.left)
    }
    val ratio = span() / next.span()
    return ratio !in 0.75..1.5 || next.frame.draws.any { draw ->
        draw.image.preview != null && frame.draws.any { it.image === draw.image.preview }
    }
}

internal fun MirTileFrame.canReveal(next: MirTileFrame): Boolean {
    fun MirTileFrame.plain() = camera.vectorPath == MapVectorPath.Cpu && !camera.vectorInspection &&
        frame.draws.isNotEmpty() && frame.draws.all { it.opacity == 1f && it.image.opaque &&
            (it.xy[4] != it.xy[6] || it.xy[5] != it.xy[7]) }
    val moving = if (camera.viewport.scale == next.camera.viewport.scale) {
        camera.viewport.center != next.camera.viewport.center &&
            frame.draws.any { old -> next.frame.draws.none { it.image === old.image } }
    } else changedGrid(next)
    return moving && camera.session == next.camera.session && camera.generation == next.camera.generation &&
        camera.vectorNight == next.camera.vectorNight &&
        camera.vectorEconomy == next.camera.vectorEconomy && plain() && next.plain()
}

/** One settled grid and one incoming grid, always projected from their original cameras. */
internal class MirZoomBlend(private val fadeTiles: Boolean = true) {
    private val arrivals = mutableMapOf<MirPixels, Long>()
    private var pendingCamera: MapCameraSnapshot? = null
    private var overview: MirTileFrame? = null
    private var stable: MirTileFrame? = null
    private var incoming: MirTileFrame? = null
    private var outgoing: MirTileFrame? = null
    private var underlay: MirTileFrame? = null
    private var elapsed = 0L
    private val replacing get() = outgoing != null && incoming?.pending == false
    val animating get() = replacing || arrivals.isNotEmpty()

    fun update(next: MirTileFrame, source: MapCameraSnapshot = next.camera) {
        val old = stable
        val previousFrame = incoming
        incoming = next
        val progressive = fadeTiles && old != null && (next.pending || underlay === old) &&
            old.canReveal(next)
        underlay = old.takeIf { progressive }
        if (progressive || !next.opaque() || old == null || !old.opaque()) {
            outgoing = null
        } else if (old.changedGrid(next)) {
            val previous = outgoing
            if (previous !== old) {
                val reversal = previous != null && previous.frame.draws.any { draw ->
                    next.frame.draws.any { it.image === draw.image }
                }
                elapsed = if (reversal) DURATION - elapsed else 0
            }
            outgoing = old
        } else if (outgoing === old) {
            // A reversed pinch returned to the grid we were holding.
            outgoing = null
        }
        updateArrivals(previousFrame, next, progressive || pendingCamera == source)
        if (!next.pending && arrivals.isEmpty()) underlay = null
        pendingCamera = source.takeIf { next.pending }
        if (!next.pending) {
            stable = next.takeIf { it.frame.draws.isNotEmpty() }
            val wide = overview
            if (stable == null || !next.opaque()) {
                overview = null
            } else if (wide == null || wide.camera.vectorNight != next.camera.vectorNight ||
                next.camera.viewport.scale <= wide.camera.viewport.scale ||
                next.camera.viewport.scale > wide.camera.viewport.scale * MAX_OVERVIEW_MAGNIFICATION ||
                !wide.camera.visibleWindow.containsCenter(next.camera.viewport.center)) {
                val previews = next.frame.draws.map { draw ->
                    draw.image.preview?.let { draw.copy(image = it) } ?: draw
                }
                overview = next.copy(frame = next.frame.copy(draws = previews)).takeIf { it.opaque() }
            }
        }
    }

    private fun updateArrivals(previous: MirTileFrame?, next: MirTileFrame, samePlan: Boolean) {
        if (!fadeTiles || outgoing != null || next.camera.vectorInspection ||
            next.camera.vectorPath != MapVectorPath.Cpu || !next.opaque() ||
            next.frame.draws.any { it.xy[4] == it.xy[6] && it.xy[5] == it.xy[7] }) {
            arrivals.clear()
            return
        }
        if (arrivals.isNotEmpty()) {
            for (draw in next.frame.draws) {
                val preview = draw.image.preview ?: continue
                arrivals[preview]?.let { arrivals[draw.image] = it }
            }
            arrivals.keys.retainAll(next.frame.draws.mapTo(mutableSetOf()) { it.image })
        }
        if (!samePlan || previous == null) return
        val visible = previous.frame.draws.mapTo(mutableSetOf()) { it.image }
        stable?.frame?.draws?.mapTo(visible) { it.image }
        for (draw in next.frame.draws) {
            if (draw.image !in visible && draw.image.preview !in visible) arrivals[draw.image] = 0L
        }
    }

    fun advance(nanos: Long) {
        val delta = nanos.coerceIn(0L, DURATION)
        val iterator = arrivals.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val age = entry.value + delta
            if (age >= DURATION) iterator.remove() else entry.setValue(age)
        }
        if (arrivals.isEmpty() && incoming?.pending == false) underlay = null
        if (!replacing) return
        elapsed += delta
        if (elapsed >= DURATION) outgoing = null
    }

    fun project(camera: MapCameraSnapshot): MirGraphicsFrame? {
        val frame = composite(camera) ?: return null
        val bounds = camera.pyramid.contentBounds ?: return frame
        return frame.clipDenseGrid(bounds, camera.visibleWindow)
    }

    private fun composite(camera: MapCameraSnapshot): MirGraphicsFrame? {
        val next = incoming ?: return null
        val projected = next.at(camera).withArrivals()
        underlay?.let { return projected.copy(backdrop = it.at(camera).draws, rasterEnd = projected.draws.size) }
        val wide = overview
        val widening = camera.viewport.scale < next.camera.viewport.scale
        val detailScale = stable?.camera?.viewport?.scale ?: next.camera.viewport.scale
        val current = if (wide != null && next.opaque() && (next.pending || widening || arrivals.isNotEmpty()) &&
            wide.camera.viewport.scale < detailScale) {
            projected.copy(backdrop = wide.at(camera).draws, rasterEnd = projected.draws.size)
        } else projected
        val old = outgoing ?: return current
        val fraction = elapsed.toFloat() / DURATION
        val alpha = 1f - fraction * fraction * (3f - 2f * fraction)
        return current.copy(rasterEnd = current.draws.size, outgoing = old.at(camera).draws.map { it.copy(opacity = alpha) })
    }

    private fun MirGraphicsFrame.withArrivals(): MirGraphicsFrame {
        if (arrivals.isEmpty()) return this
        return copy(draws = draws.map { draw ->
            val age = arrivals[draw.image] ?: return@map draw
            val t = age.toFloat() / DURATION
            draw.copy(opacity = INITIAL_OPACITY + (1f - INITIAL_OPACITY) * t * t * (3f - 2f * t))
        })
    }

    private fun MapWindow.containsCenter(center: MapPoint) = center.x in left..right && center.y in top..bottom

    private fun MirTileFrame.at(target: MapCameraSnapshot) =
        if (camera.visibleWindow == target.visibleWindow) frame else frame.reproject(camera.visibleWindow, target.visibleWindow)

    private fun MirTileFrame.opaque() = frame.draws.all { it.opacity == 1f && it.image.opaque }

    private companion object {
        const val MAX_OVERVIEW_MAGNIFICATION = 32.0
        const val INITIAL_OPACITY = .12f
        const val DURATION = 120_000_000L
    }
}
