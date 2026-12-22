/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import bes.max.bmaps.core.mapengine.camera.contains
import bes.max.bmaps.core.mapengine.MapConfig
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.MirGestureRotation
import bes.max.bmaps.core.mapengine.camera.content
import bes.max.bmaps.core.mapengine.camera.coverageWindow
import bes.max.bmaps.core.mapengine.tiles.MirTileFrame
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import bes.max.bmaps.core.mapengine.vector.clipDenseGrid
import androidx.compose.ui.unit.IntSize
import bes.max.mir.tiles.tileArrivalOpacity
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

internal fun mirCamera(
    session: Long,
    generation: Int,
    config: MapConfig,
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
    if (!x.isFinite() || !y.isFinite()) return null
    val ground = perspective?.let { it.ground(bes.max.mir.ScenePoint(x,y)) ?: return null }
    val dx = (ground?.x ?: x) - cx
    val dy = (ground?.y ?: y) - cy
    val px = cx + rotation.inverseX(dx, dy)
    val py = cy + rotation.inverseY(dx, dy)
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
    if (sourceLevel != null && next.sourceLevel != null && sourceLevel != next.sourceLevel) return true
    val ratio = if (sourceLevel != null && next.sourceLevel != null) 1.0 else span() / next.span()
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
    private var fadeOrigin: MapCameraSnapshot? = null
    private var overview: MirTileFrame? = null
    private var localOverview: MirTileFrame? = null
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
        val continuingFade = !next.pending && old?.camera == next.camera && arrivals.isNotEmpty()
        if (!continuingFade) underlay = old.takeIf { progressive }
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
        if (!continuingFade && arrivals.isNotEmpty() && underlay == null && old?.camera == next.camera &&
            overview?.camera == next.camera && old.opaque()) underlay = old
        pendingCamera = source.takeIf { next.pending }
        if (!next.pending) {
            if (!continuingFade) fadeOrigin = old?.camera
            stable = next.takeIf { it.frame.draws.isNotEmpty() }
            if (stable == null || !next.opaque()) {
                overview = null
                localOverview = null
            } else if (overview == null || arrivals.isEmpty()) {
                // Capture the first complete view even if a gesture interrupts its startup fade.
                rememberOverview(next, fadeOrigin)
            }
        }
    }

    private fun rememberOverview(next: MirTileFrame, last: MapCameraSnapshot?) {
        val wide = overview
        val scale = next.camera.viewport.scale
        val center = next.camera.viewport.center
        val continuous = last != null && scale <= last.viewport.scale * MAX_OVERVIEW_MAGNIFICATION &&
            last.visibleWindow.containsCenter(center)
        if (wide == null || wide.camera.vectorNight != next.camera.vectorNight ||
            scale <= wide.camera.viewport.scale || !wide.camera.visibleWindow.containsCenter(center) ||
            !continuous && !wide.usableAt(scale)) {
            overview = next.previews()
            localOverview = null
        } else if (!wide.usableAt(scale)) {
            // Keep the return to fit available without stretching a world tile across a street.
            val local = localOverview
            if (local == null || scale <= local.camera.viewport.scale || !local.usableAt(scale) ||
                !local.camera.visibleWindow.containsCenter(center)) localOverview = next.previews()
        }
    }

    private fun MirTileFrame.usableAt(scale: Double) =
        scale <= camera.viewport.scale * MAX_OVERVIEW_MAGNIFICATION

    private fun MirTileFrame.previews(): MirTileFrame? {
        val previews = frame.draws.map { draw ->
            draw.image.preview?.let { draw.copy(image = it) } ?: draw
        }
        return copy(frame = frame.copy(draws = previews)).takeIf { it.opaque() }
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
        val fading = arrivals.isNotEmpty()
        val iterator = arrivals.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val age = entry.value + delta
            if (age >= DURATION) iterator.remove() else entry.setValue(age)
        }
        if (fading && arrivals.isEmpty() && incoming?.pending == false) {
            stable?.let { rememberOverview(it, fadeOrigin) }
            underlay = null
        }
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
        val sharp = underlay
        val scale = camera.viewport.scale
        val wide = overview?.takeIf { it.usableAt(scale) } ?: localOverview?.takeIf { it.usableAt(scale) }
        val reference = sharp ?: stable ?: next
        val exposed = camera.exposesMoreThan(reference.camera)
        val showWide = wide != null && next.opaque() && wide.camera.viewport.scale < reference.camera.viewport.scale &&
            (exposed || sharp == null && (next.pending || arrivals.isNotEmpty()))
        val background = if (showWide) wide.at(camera).draws else emptyList()
        val detail = sharp?.at(camera)?.draws.orEmpty()
        val backdrop = projected.backdropTiles(background, detail)
        val current = if (backdrop.isEmpty()) projected else
            projected.copy(backdrop = backdrop, rasterEnd = projected.draws.size)
        val old = outgoing ?: return current
        val fraction = elapsed.toFloat() / DURATION
        val alpha = 1f - fraction * fraction * (3f - 2f * fraction)
        return current.copy(rasterEnd = current.draws.size, outgoing = old.at(camera).draws.map { it.copy(opacity = alpha) })
    }

    private fun MirGraphicsFrame.backdropTiles(
        background: List<MirGraphicsQuad>,
        detail: List<MirGraphicsQuad>,
    ): List<MirGraphicsQuad> {
        if (background.isEmpty()) return detail
        if (detail.isEmpty()) return background
        // Reserve the theme slot and prioritize broad coverage over detail when three grids compete.
        if (draws.size + background.size + detail.size < MAX_RASTER_TEXTURES) return background + detail
        val images = draws.mapTo(mutableSetOf()) { it.image }
        background.mapTo(images) { it.image }
        return background + detail.filter { draw ->
            draw.image in images || images.size < MAX_RASTER_TEXTURES - 1 && images.add(draw.image)
        }
    }

    private fun MapCameraSnapshot.exposesMoreThan(previous: MapCameraSnapshot): Boolean {
        if (viewport == previous.viewport) return false
        val before = previous.coverageWindow
        val after = coverageWindow
        val content = pyramid.content
        return max(after.left, content.left) < before.left || min(after.right, content.right) > before.right ||
            max(after.top, content.top) < before.top || min(after.bottom, content.bottom) > before.bottom
    }

    private fun MirGraphicsFrame.withArrivals(): MirGraphicsFrame {
        if (arrivals.isEmpty()) return this
        return copy(draws = draws.map { draw ->
            val age = arrivals[draw.image] ?: return@map draw
            draw.copy(opacity = tileArrivalOpacity(age))
        })
    }

    private fun MapWindow.containsCenter(center: MapPoint) = center.x in left..right && center.y in top..bottom

    private fun MirTileFrame.at(target: MapCameraSnapshot) =
        if (camera.visibleWindow == target.visibleWindow) frame else frame.reproject(camera.visibleWindow, target.visibleWindow)

    private fun MirTileFrame.opaque() = frame.draws.all { it.opacity == 1f && it.image.opaque }

    private companion object {
        const val MAX_OVERVIEW_MAGNIFICATION = 32.0
        const val DURATION = 120_000_000L
    }
}
