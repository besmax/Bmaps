/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import bes.max.bmaps.core.mapengine.graphics.MAX_PATH_POINTS
import bes.max.bmaps.core.mapengine.graphics.MAX_QUADS
import bes.max.bmaps.core.mapengine.graphics.MIR_PIN_SIZE
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.graphics.texture


import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.MirGestureRotation
import bes.max.bmaps.core.mapengine.camera.surfaceHeight
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.overlay.MapPathTexture
import bes.max.bmaps.core.mapengine.overlay.MapStroke
import bes.max.bmaps.core.mapengine.overlay.MapStrokeFrame
import bes.max.bmaps.core.mapengine.overlay.artworkQuad
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet

private const val MAX_OVERLAY_TEXTURES = 16
private const val MAX_OVERLAY_BYTES = 2 * 1024 * 1024L
internal const val MAX_RASTER_TEXTURES = 64
private const val MAX_RASTER_UPLOAD_BYTES = 8 * 1024 * 1024L
private const val MAX_OVERLAY_INPUTS = 100_000
private const val MAX_FILL_EDGE_VISITS = 1_048_576L
internal const val MIR_STROKE_RADIUS = 1.5
private const val FILL_OPACITY = 0.22f
private const val PIN_TEXTURE_BYTES = MIR_PIN_SIZE * MIR_PIN_SIZE * 4
private const val PIN_KEY_FLAG = 1 shl 24

internal fun MirGraphicsFrame.withBackground(color: Color): MirGraphicsFrame {
    val rgb = color.toArgb() and 0xffffff
    val image = texturePixels.value[rgb] ?: cachedPixels(rgb) { solid(rgb) }
    val right = width.toFloat()
    val bottom = height.toFloat()
    val quad = MirGraphicsQuad(image, floatArrayOf(0f, 0f, right, 0f, right, bottom, 0f, bottom), 1f)
    return copy(draws = listOf(quad) + draws, rasterEnd = rasterEnd + 1, rasterStart = rasterStart + 1)
}

private fun solid(rgb: Int) =
    MirPixels(1, 1, byteArrayOf((rgb ushr 16).toByte(), (rgb ushr 8).toByte(), rgb.toByte(), -1))

internal class MirOverlayFrame(
    val frame: MirGraphicsFrame,
    val markers: List<MapMarker>,
    val paths: List<MirDrawnPath>,
)

internal class MirDrawnPath(val path: MapPath, val first: Int, val strokeStart: Int, val end: Int, val radius: Float? = null, val stride: Int = 1)

// Keep only the last completed projection. Hit owners, textures and admission belong to the new frame.
internal class MirGeometryCache {
    private val lastProjection = MutableStateFlow<Projection?>(null)
    internal val retainedPinCount get() = lastProjection.value?.pins?.size ?: 0

    fun render(frame: MirGraphicsFrame, camera: MapCameraSnapshot, paths: List<MapPath>, markers: List<MapMarker>) =
        frame.projectGeometry(camera, paths, markers, lastProjection)
}

private class Projection(val camera: MapCameraSnapshot, val width: Int, val height: Int) {
    val pins = HashMap<String, PinMesh>()
    val paths = HashMap<String, PathMesh>()
    val strokes = HashMap<MapStroke, MapStrokeFrame>()
}

private class PinMesh(marker: MapMarker, val xy: FloatArray) {
    private val point = marker.position
    private val anchor = marker.anchor
    private val pose = marker.artwork?.pose
    private val alpha = marker.color.alpha
    private val size = marker.artwork?.sizePx
    private val width = marker.artwork?.image?.width
    private val height = marker.artwork?.image?.height

    fun matches(marker: MapMarker): Boolean {
        val art = marker.artwork
        if (point != marker.position || anchor != marker.anchor) return false
        if (art == null) return pose == null
        return pose == art.pose && alpha == marker.color.alpha && size == art.sizePx &&
            width == art.image.width && height == art.image.height && art.image.visible
    }
}

private class PathMesh(
    val points: List<MapPoint>,
    val filled: Boolean,
    val vertices: List<FloatArray>,
    val strokeOffset: Int,
    val fillVisits: Long,
)

internal fun MirGraphicsFrame.withGeometry(
    camera: MapCameraSnapshot,
    paths: List<MapPath>,
    markers: List<MapMarker>,
): MirOverlayFrame = MirGeometryCache().render(this, camera, paths, markers)

private fun MirGraphicsFrame.projectGeometry(
    camera: MapCameraSnapshot,
    paths: List<MapPath>,
    markers: List<MapMarker>,
    lastProjection: MutableStateFlow<Projection?>,
): MirOverlayFrame {
    val base = if (draws.size > MAX_QUADS) copy(draws = draws.take(MAX_QUADS)) else this
    val window = camera.visibleWindow
    val spanX = window.right - window.left
    val spanY = window.bottom - window.top
    if (base.draws.size == MAX_QUADS || width <= 0 || height <= 0 || (paths.isEmpty() && markers.isEmpty()) ||
        !spanX.isFinite() || !spanY.isFinite() || spanX <= 0.0 || spanY <= 0.0) {
        lastProjection.value = null
        paths.take(MAX_OVERLAY_INPUTS).forEach { it.stroke?.skipped() }
        return MirOverlayFrame(base, markers.filterNot { it.gpu }, emptyList())
    }

    val count = minOf(markers.size, MAX_OVERLAY_INPUTS)
    val ordered = paths.isEmpty() && markers.inDrawOrder(count)
    val last = lastProjection.value
    val previous = last?.takeIf { it.camera == camera && it.width == width && it.height == height }
    val projection = Projection(camera, width, height)
    val geometry = MirGeometry(width.toDouble(), height.toDouble(), window, camera.viewport.rotation,
        draws, if (ordered) count else 0, previous, projection,
        retainPins = previous != null || (last == null && count <= 1024))
    val admitted = BooleanArray(count)
    if (ordered) geometry.addOrderedPins(markers, admitted) else geometry.addOverlays(paths, markers, admitted)
    val frame = if (geometry.draws.size == draws.size) this else copy(draws = geometry.draws)
    val visible = markers.filterIndexedTo(ArrayList(minOf(count, MAX_QUADS))) { index, marker ->
        !marker.gpu || index < count && admitted[index]
    }
    lastProjection.compareAndSet(last, projection)
    return MirOverlayFrame(frame, visible, geometry.paths)
}

private fun List<MapMarker>.inDrawOrder(count: Int): Boolean {
    val input = iterator()
    var previous = Float.NEGATIVE_INFINITY
    repeat(count) {
        val marker = input.next()
        if (marker.gpu && marker.zIndex.isFinite()) {
            if (marker.zIndex.compareTo(previous) < 0) return false
            previous = marker.zIndex
        }
    }
    return true
}

private fun MirGeometry.addOrderedPins(markers: List<MapMarker>, admitted: BooleanArray) {
    val first = draws.size
    val input = markers.listIterator(admitted.size)
    // Reserve front to back so higher z and later ties survive both texture and quad limits.
    while (input.hasPrevious() && remaining > 0) {
        val marker = input.previous()
        if (!marker.gpu || !marker.zIndex.isFinite()) continue
        val quad = reservePin(marker) ?: continue
        admitted[input.nextIndex()] = true
        appendReservedPin(quad)
    }
    draws.subList(first, draws.size).reverse()
}

private fun MirGeometry.addOverlays(paths: List<MapPath>, markers: List<MapMarker>, admitted: BooleanArray) {
    val overlays = buildList<Overlay> {
        paths.asSequence().take(MAX_OVERLAY_INPUTS).filter { it.zIndex.isFinite() }.forEach { add(Overlay.Path(it)) }
        markers.asSequence().take(admitted.size).forEachIndexed { index, marker ->
            if (marker.gpu && marker.zIndex.isFinite()) add(Overlay.Pin(marker, index))
        }
    }.sortedBy { it.zIndex }
    for (overlay in overlays.asReversed()) {
        if (remaining == 0) break
        if (overlay is Overlay.Pin) {
            overlay.quad = reservePin(overlay.marker)
            admitted[overlay.index] = overlay.quad != null
        }
    }
    for (overlay in overlays) {
        when (overlay) {
            is Overlay.Path -> if (remaining > 0) addPath(overlay.path) else overlay.path.stroke?.skipped()
            is Overlay.Pin -> overlay.quad?.let(::appendReservedPin)
        }
    }
}

private sealed interface Overlay {
    val zIndex: Float

    class Path(val path: MapPath) : Overlay { override val zIndex get() = path.zIndex }
    class Pin(val marker: MapMarker, val index: Int) : Overlay {
        override val zIndex get() = marker.zIndex
        var quad: MirGraphicsQuad? = null
    }
}

private class MirGeometry(
    private val width: Double,
    private val height: Double,
    private val window: MapWindow,
    degrees: Double,
    raster: List<MirGraphicsQuad>,
    expectedPins: Int,
    private val previous: Projection?,
    private val projection: Projection,
    // During camera movement, defer the ID table until a pose repeats.
    private val retainPins: Boolean,
) {
    val draws = ArrayList<MirGraphicsQuad>(minOf(MAX_QUADS, raster.size + expectedPins)).apply { addAll(raster) }
    private val rotation = if (degrees == 0.0) null else MirGestureRotation(degrees)
    val paths = mutableListOf<MirDrawnPath>()
    private var reservedPins = 0
    val remaining get() = MAX_QUADS - draws.size - reservedPins
    private val rasterImages = raster.mapTo(mutableSetOf()) { it.image }
    private val overlayImages = mutableSetOf<MirPixels>()
    private var lastAdmitted: MirPixels? = null
    private val admittedTextures = mutableMapOf<Int, MirPixels>()
    private var textureSlots = minOf(MAX_OVERLAY_TEXTURES, MAX_RASTER_TEXTURES - rasterImages.size)
    private var textureBytes = minOf(MAX_OVERLAY_BYTES, MAX_RASTER_UPLOAD_BYTES - rasterImages.sumOf { (it.preview ?: it).rgba.size.toLong() })
    private var pointBudget = MAX_PATH_POINTS
    private var fillBudget = MAX_FILL_EDGE_VISITS

    fun reservePin(marker: MapMarker): MirGraphicsQuad? {
        val mesh = previous?.pins?.get(marker.id)?.takeIf { it.matches(marker) }
        val artwork = marker.artwork
        if (artwork != null) {
            val quad = if (mesh != null) {
                MirGraphicsQuad(artwork.image.pixels, mesh.xy, marker.color.alpha * artwork.pose.opacity)
            } else project(marker.position) { x, y ->
                marker.artworkQuad(x.toFloat(), y.toFloat(), width, height)
            } ?: return null
            if (!admit(quad.image)) return null
            if (retainPins) projection.pins[marker.id] = mesh ?: PinMesh(marker, quad.xy)
            reservedPins++
            return quad
        }
        val argb = marker.color.toArgb()
        val opacity = argb.ushr(24) / 255f
        if (opacity == 0f) return null
        val xy = mesh?.xy ?: pinVertices(marker) ?: return null
        val rgb = argb and 0xffffff
        val key = PIN_KEY_FLAG or rgb
        val cached = admittedTextures[key] ?: texturePixels.value[key]
        if (cached == null && (textureSlots <= 0 || textureBytes < PIN_TEXTURE_BYTES)) return null
        val image = cached ?: cachedPixels(key) { pinPixels(rgb) }
        if (!admit(image)) return null
        admittedTextures[key] = image

        if (retainPins) projection.pins[marker.id] = mesh ?: PinMesh(marker, xy)
        reservedPins++
        return MirGraphicsQuad(image, xy, opacity)
    }

    private fun pinVertices(marker: MapMarker): FloatArray? {
        val center = project(marker.position) ?: return null
        val radius = MIR_PIN_SIZE / 2.0
        val left = center.x - radius
        val right = center.x + radius
        val bottom = center.y + if (marker.anchor == MapMarkerAnchor.CENTER) radius else 0.0
        val top = bottom - MIR_PIN_SIZE
        if (right <= 0 || left >= width || bottom <= 0 || top >= height) return null
        // The native scissor clips partial pins without changing the full-texture UVs.
        return floatArrayOf(
            left.toFloat(), top.toFloat(), right.toFloat(), top.toFloat(),
            right.toFloat(), bottom.toFloat(), left.toFloat(), bottom.toFloat(),
        )
    }

    fun appendReservedPin(quad: MirGraphicsQuad) {
        reservedPins--
        draws.add(quad)
    }

    private fun addStroke(path: MapPath, stroke: MapStroke): Boolean {
        if (path.filled || stroke.fallback !== path.points || stroke.source.path.id != path.id) return false
        val budget = remaining / 3
        val cached = previous?.strokes?.get(stroke)?.takeIf {
            it.budget == budget || (!it.reduced && (it.projection?.edgeCount ?: Int.MAX_VALUE) <= budget)
        } ?: stroke.project(projection.camera, width.toInt(), height.toInt(), budget)
        projection.strokes[stroke] = cached
        val quads = cached.projection?.draws(remaining, path.dashOffsetPx)
        if (quads == null || (quads.isNotEmpty() && !admit(quads.first().image))) {
            stroke.report(cached, true)
            return false
        }
        stroke.report(cached, false)
        if (quads.isEmpty()) return true
        val start = draws.size
        draws.addAll(quads)
        if (path.clickable) paths.add(MirDrawnPath(path, start, start, draws.size,
            stroke.source.path.style.widthPx.toFloat() / 2, stride = 3))
        return true
    }

    fun addPath(path: MapPath) {
        val argb = path.color.toArgb()
        val opacity = argb.ushr(24) / 255f
        if (opacity == 0f) return
        if (projection.camera.perspective == null && path.stroke != null && addStroke(path, path.stroke)) return
        val texture = path.texture
        if (projection.camera.perspective == null && texture != null && texture.matches(path) && addTexture(path, texture, opacity)) return
        if (path.points.size !in 2..pointBudget) return
        val rgb = argb and 0xffffff
        val cached = admittedTextures[rgb] ?: texturePixels.value[rgb]
        if (cached != null) {
            if (!canAdmit(cached)) return
        } else if (textureSlots <= 0 || textureBytes < 4) {
            return
        }

        pointBudget -= path.points.size
        val start = draws.size
        val mesh = previous?.paths?.get(path.id)?.takeIf {
            it.filled == path.filled && it.vertices.size <= remaining && it.fillVisits <= fillBudget &&
                it.points == path.points
        }
        val image: MirPixels
        val strokeStart: Int
        if (mesh != null) {
            image = cached ?: cachedPixels(rgb) { solid(rgb) }
            fillBudget -= mesh.fillVisits
            strokeStart = start + mesh.strokeOffset
            for (xy in mesh.vertices) {
                draws.add(MirGraphicsQuad(image, xy, if (draws.size < strokeStart) opacity * FILL_OPACITY else opacity))
            }
            projection.paths[path.id] = mesh
        } else {
            val points = projectPath(path)
            if (!hasVisibleBounds(points)) return
            image = cached ?: cachedPixels(rgb) { solid(rgb) }
            val repeatedEnd = points.first() != null && points.first() == points.last()
            val ring = if (repeatedEnd) points.subList(0, points.lastIndex) else points
            val before = fillBudget
            val complete = !path.filled || ring.size < 3 || ring.any { it == null } ||
                addFill(ring.filterNotNull(), image, opacity * FILL_OPACITY)
            if (!complete) draws.subList(start, draws.size).clear()
            strokeStart = draws.size
            addStroke(simplifyStroke(ring), path.filled || repeatedEnd, image, opacity)
            // A truncated stroke or rejected fill must be retried if the next frame has more room.
            if (complete && remaining > 0 && draws.size > start) {
                projection.paths[path.id] = PathMesh(path.points.toList(), path.filled,
                    draws.subList(start, draws.size).map { it.xy }, strokeStart - start, before - fillBudget)
            }
        }
        if (draws.size > start) {
            if (path.clickable) paths.add(MirDrawnPath(path, start, strokeStart, draws.size))
            admit(image)
            admittedTextures[rgb] = image
        }
    }

    private fun addTexture(path: MapPath, texture: MapPathTexture, opacity: Float): Boolean {
        val b = texture.bounds
        val corners = listOf(MapPoint(b.left, b.top), MapPoint(b.right, b.top),
            MapPoint(b.right, b.bottom), MapPoint(b.left, b.bottom)).map { project(it) ?: return false }
        if (!hasVisibleBounds(corners)) return true
        val xy = FloatArray(8) { i ->
            val corner = corners[i / 2]
            (if (i % 2 == 0) corner.x else corner.y).toFloat()
        }
        if (xy.any { !(it * 2).isFinite() }) return false
        val area = (xy[2] - xy[0]).toDouble() * (xy[7] - xy[1]) -
            (xy[3] - xy[1]).toDouble() * (xy[6] - xy[0])
        if (!(area > 0) || !admit(texture.image)) return false
        val start = draws.size
        draws.add(MirGraphicsQuad(texture.image, xy, opacity))
        if (path.clickable) paths.add(MirDrawnPath(path, start, start, start + 1))
        return true
    }

    private fun hasVisibleBounds(points: List<Pixel?>): Boolean {
        var left = Double.POSITIVE_INFINITY
        var top = Double.POSITIVE_INFINITY
        var right = Double.NEGATIVE_INFINITY
        var bottom = Double.NEGATIVE_INFINITY
        for (point in points) {
            if (point == null) continue
            left = minOf(left, point.x)
            top = minOf(top, point.y)
            right = maxOf(right, point.x)
            bottom = maxOf(bottom, point.y)
        }
        return left - MIR_STROKE_RADIUS < width && right + MIR_STROKE_RADIUS > 0.0 &&
            top - MIR_STROKE_RADIUS < height && bottom + MIR_STROKE_RADIUS > 0.0
    }

    private fun projectPath(path: MapPath): List<Pixel?> {
        val view = projection.camera.perspective ?: return path.points.map(::project)
        val margin = minOf(8.0, height * .02)
        fun ground(y: Double) = view.ground(bes.max.mir.ScenePoint(0.0, y))?.y
        val top = ground(-margin) ?: return emptyList()
        val bottom = ground(height + margin) ?: return emptyList()
        val flat = path.points.map { flatPixel(it, ::Pixel) }
        val points = if (path.filled && flat.none { it == null }) {
            val upper = flat.filterNotNull().clip({ it.y >= top }) { a,b -> intersectY(a,b,top) }
            if (upper.isEmpty()) return emptyList()
            upper.clip({ it.y <= bottom }) { a,b -> intersectY(a,b,bottom) }
        } else buildList<Pixel?> {
            // Clip each run before dividing by depth. Never join separate runs across the eye.
            var previous: Pixel? = null
            for (point in flat) {
                val a = previous
                if (a != null && point != null) {
                    if (a.y < top && point.y >= top) add(intersectY(a,point,top))
                    if (a.y > bottom && point.y <= bottom) add(intersectY(a,point,bottom))
                    if (point.y < top && a.y >= top) add(intersectY(a,point,top))
                    if (point.y > bottom && a.y <= bottom) add(intersectY(a,point,bottom))
                }
                add(point?.takeIf { it.y in top..bottom })
                previous = point
            }
        }
        return points.map { point ->
            point?.let {
                val z = if (projection.camera.terrain == null) 0.0 else projection.camera.surfaceHeight(
                    MapPoint(window.left + it.x/width*(window.right-window.left),
                        window.top + it.y/height*(window.bottom-window.top)))
                view.project(bes.max.mir.ScenePoint(it.x,it.y), z)
            }?.let { Pixel(it.x,it.y) }
        }
    }

    private fun project(point: MapPoint): Pixel? = project(point, ::Pixel)

    private inline fun <T> project(point: MapPoint, result: (Double, Double) -> T): T? {
        val view = projection.camera.perspective ?: return flatPixel(point, result)
        val pixel = flatPixel(point, ::Pixel) ?: return null
        val projected = view.project(bes.max.mir.ScenePoint(pixel.x, pixel.y), projection.camera.surfaceHeight(point)) ?: return null
        return result(projected.x, projected.y)
    }

    private inline fun <T> flatPixel(point: MapPoint, result: (Double, Double) -> T): T? {
        val x = (point.x - window.left) / (window.right - window.left) * width
        val y = (point.y - window.top) / (window.bottom - window.top) * height
        if (rotation != null) {
            val dx = x - width / 2
            val dy = y - height / 2
            val px = width / 2 + rotation.c * dx - rotation.s * dy
            val py = height / 2 + rotation.s * dx + rotation.c * dy
            return if (px in -1e100..1e100 && py in -1e100..1e100) result(px, py) else null
        }
        // Preserve room for differences and products used in clipping and intersection tests.
        return if (x in -1e100..1e100 && y in -1e100..1e100) result(x, y) else null
    }

    private fun canAdmit(image: MirPixels) = image in rasterImages || image in overlayImages ||
        (textureSlots > 0 && image.rgba.size <= textureBytes)

    private fun admit(image: MirPixels): Boolean {
        if (lastAdmitted === image) return true
        if (!canAdmit(image)) return false
        if (image !in rasterImages && overlayImages.add(image)) {
            textureSlots--
            textureBytes -= image.rgba.size
        }
        lastAdmitted = image
        return true
    }

    private fun addFill(ring: List<Pixel>, image: MirPixels, opacity: Float): Boolean {
        val edges = ring.indices.mapNotNull { index ->
            val a = ring[index]
            val b = ring[(index + 1) % ring.size]
            when {
                a.y == b.y || maxOf(a.y, b.y) <= 0.0 || minOf(a.y, b.y) >= height -> null
                a.y < b.y -> FillEdge(a, b)
                else -> FillEdge(b, a)
            }
        }
        val bands = edges.flatMap { listOf(it.top.y.coerceAtLeast(0.0), it.bottom.y.coerceAtMost(height)) }
            .distinct().sorted()
        val visits = edges.size.toLong() * (bands.size - 1).coerceAtLeast(0)
        if (visits > fillBudget) return false
        fillBudget -= visits

        // Between consecutive vertex heights each pair of edges encloses an even-odd fill band.
        for (index in 1 until bands.size) {
            val top = bands[index - 1]
            val bottom = bands[index]
            val spans = edges.mapNotNull { edge ->
                if (edge.top.y > top || edge.bottom.y < bottom) null else FillSpan(edge.xAt(top), edge.xAt(bottom))
            }.sortedWith(compareBy<FillSpan> { it.topX + it.bottomX }.thenBy { it.topX })
            if (spans.size % 2 != 0) return false
            for (i in 1 until spans.size) {
                if (spans[i - 1].topX > spans[i].topX || spans[i - 1].bottomX > spans[i].bottomX) return false
            }
            for (i in spans.indices step 2) {
                val left = spans[i]
                val right = spans[i + 1]
                if (!appendClipped(listOf(
                        Pixel(left.topX, top), Pixel(right.topX, top),
                        Pixel(right.bottomX, bottom), Pixel(left.bottomX, bottom),
                    ), image, opacity)) return false
            }
        }
        return true
    }

    private fun addStroke(points: List<Pixel?>, closed: Boolean, image: MirPixels, opacity: Float) {
        if (points.size < 2) return
        val edgeCount = if (closed && points.size > 2) points.size else points.lastIndex
        var previous = if (edgeCount == points.size) segment(points.last(), points.first()) else null
        for (index in 0 until edgeCount) {
            if (remaining == 0) return
            val a = points[index]
            val b = points[(index + 1) % points.size]
            if (a != null && a == b) continue
            val current = segment(a, b)
            if (current != null) {
                if (!appendClipped(listOf(
                        current.start - current.normal, current.end - current.normal,
                        current.end + current.normal, current.start + current.normal,
                    ), image, opacity)) return
                if (previous != null && previous.end == current.start) {
                    val turn = cross(previous.normal, current.normal)
                    val join = when {
                        turn > 0 -> listOf(current.start, current.start - previous.normal, current.start - current.normal)
                        turn < 0 -> listOf(current.start, current.start + current.normal, current.start + previous.normal)
                        else -> null
                    }
                    if (join != null && !appendClipped(join, image, opacity)) return
                }
            }
            previous = current
        }
    }

    private fun appendClipped(points: List<Pixel>, image: MirPixels, opacity: Float): Boolean {
        var clipped = points
        if (clipped.any { it.x < 0.0 }) clipped = clipped.clip({ it.x >= 0.0 }) { a, b -> intersectX(a, b, 0.0) }
        if (clipped.any { it.x > width }) clipped = clipped.clip({ it.x <= width }) { a, b -> intersectX(a, b, width) }
        if (clipped.any { it.y < 0.0 }) clipped = clipped.clip({ it.y >= 0.0 }) { a, b -> intersectY(a, b, 0.0) }
        if (clipped.any { it.y > height }) clipped = clipped.clip({ it.y <= height }) { a, b -> intersectY(a, b, height) }
        if (clipped.size < 3) return true
        if (clipped.size == 4) {
            val (a, b, c, d) = clipped
            val first = area(a, b, c) != 0.0
            val second = area(a, c, d) != 0.0
            return when {
                first && second -> append(a, b, c, d, image, opacity)
                first -> append(a, b, c, c, image, opacity)
                second -> append(a, c, d, d, image, opacity)
                else -> true
            }
        }
        val a = clipped.first()
        for (index in 1 until clipped.lastIndex) {
            val b = clipped[index]
            val c = clipped[index + 1]
            if (area(a, b, c) != 0.0 && !append(a, b, c, c, image, opacity)) return false
        }
        return true
    }

    private fun append(a: Pixel, b: Pixel, c: Pixel, d: Pixel, image: MirPixels, opacity: Float): Boolean {
        if (remaining == 0) return false
        draws.add(MirGraphicsQuad(image, floatArrayOf(
            a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(),
            c.x.toFloat(), c.y.toFloat(), d.x.toFloat(), d.y.toFloat(),
        ), opacity))
        return true
    }
}

private data class Pixel(val x: Double, val y: Double) {
    operator fun plus(other: Pixel) = Pixel(x + other.x, y + other.y)
    operator fun minus(other: Pixel) = Pixel(x - other.x, y - other.y)
}

private data class FillEdge(val top: Pixel, val bottom: Pixel) {
    fun xAt(y: Double): Double = when (y) {
        top.y -> top.x
        bottom.y -> bottom.x
        else -> interpolate(top.x, bottom.x, (y - top.y) / (bottom.y - top.y))
    }
}

private data class FillSpan(val topX: Double, val bottomX: Double)
private data class StrokeSegment(val start: Pixel, val end: Pixel, val normal: Pixel)

private fun simplifyStroke(points: List<Pixel?>): List<Pixel?> = buildList {
    for ((index, point) in points.withIndex()) {
        val previous = lastOrNull()
        // Keep both ends of each run, including those separated by an invalid projection.
        if (point == null || previous == null || points.getOrNull(index + 1) == null ||
            hypot(point.x - previous.x, point.y - previous.y) >= 0.5) add(point)
    }
}

private fun segment(a: Pixel?, b: Pixel?): StrokeSegment? {
    if (a == null || b == null || a == b) return null
    val delta = b - a
    val length = hypot(delta.x, delta.y)
    return StrokeSegment(a, b, Pixel(-delta.y / length * MIR_STROKE_RADIUS, delta.x / length * MIR_STROKE_RADIUS))
}

private fun cross(a: Pixel, b: Pixel) = a.x * b.y - a.y * b.x
private fun area(a: Pixel, b: Pixel, c: Pixel) = cross(b - a, c - a)

private fun interpolate(a: Double, b: Double, fraction: Double) = a * (1.0 - fraction) + b * fraction

private fun intersectX(a: Pixel, b: Pixel, x: Double) =
    Pixel(x, interpolate(a.y, b.y, (x - a.x) / (b.x - a.x)))

private fun intersectY(a: Pixel, b: Pixel, y: Double) =
    Pixel(interpolate(a.x, b.x, (y - a.y) / (b.y - a.y)), y)

private inline fun List<Pixel>.clip(
    inside: (Pixel) -> Boolean,
    intersection: (Pixel, Pixel) -> Pixel,
): List<Pixel> = buildList {
    var previous = this@clip.last()
    var previousInside = inside(previous)
    for (current in this@clip) {
        val currentInside = inside(current)
        if (currentInside != previousInside) add(intersection(previous, current))
        if (currentInside) add(current)
        previous = current
        previousInside = currentInside
    }
}

private val texturePixels = MutableStateFlow<Map<Int, MirPixels>>(emptyMap())

private fun cachedPixels(key: Int, create: () -> MirPixels): MirPixels {
    val image = create()
    return texturePixels.updateAndGet { cached ->
        if (key in cached) cached else {
            val retained = if (cached.size < MAX_RASTER_TEXTURES) cached else cached - cached.keys.first()
            retained + (key to image)
        }
    }.getValue(key)
}

private fun pinPixels(rgb: Int): MirPixels {
    val rgba = ByteArray(PIN_TEXTURE_BYTES)
    val radius = MIR_PIN_SIZE / 2.0
    for (y in 0 until MIR_PIN_SIZE) for (x in 0 until MIR_PIN_SIZE) {
        val distance = hypot(x + 0.5 - radius, y + 0.5 - radius)
        val alpha = ((radius - distance).coerceIn(0.0, 1.0) * 255).roundToInt()
        val offset = (y * MIR_PIN_SIZE + x) * 4
        rgba[offset] = (((rgb ushr 16) * alpha + 127) / 255).toByte()
        rgba[offset + 1] = ((((rgb ushr 8) and 255) * alpha + 127) / 255).toByte()
        rgba[offset + 2] = (((rgb and 255) * alpha + 127) / 255).toByte()
        rgba[offset + 3] = alpha.toByte()
    }
    return MirPixels(MIR_PIN_SIZE, MIR_PIN_SIZE, rgba)
}

internal fun MirGraphicsFrame.withVectorDraws(commands: List<MirGraphicsQuad>, at: Int = draws.size): MirGraphicsFrame {
    if (commands.isEmpty() || commands.size > MAX_QUADS - draws.size) return this
    val images = draws.mapTo(mutableSetOf()) { it.image }
    commands.mapTo(images) { it.image }
    if (images.size > MAX_RASTER_TEXTURES ||
        images.sumOf { (it.preview ?: it).rgba.size.toLong() } > MAX_RASTER_UPLOAD_BYTES) return this
    return copy(draws = draws.toMutableList().apply { addAll(at, commands) })
}

internal fun MirOverlayFrame.insertVectors(at: Int, commands: List<MirGraphicsQuad>): MirOverlayFrame {
    val combined = frame.withVectorDraws(commands, at)
    if (combined === frame) return this
    val n = commands.size
    return MirOverlayFrame(combined, markers, paths.map {
        MirDrawnPath(it.path, it.first + n, it.strokeStart + n, it.end + n, it.radius, it.stride)
    })
}

internal fun MirOverlayFrame.insertSymbols(
    at: Int, labels: List<MirGraphicsQuad>, icons: List<MirGraphicsQuad>,
): MirOverlayFrame {
    val named = insertVectors(at, labels)
    if (icons.isEmpty()) return named
    val images = named.frame.draws.mapTo(mutableSetOf()) { it.image }
    var bytes = images.sumOf { (it.preview ?: it).rgba.size.toLong() }
    var remaining = MAX_QUADS - named.frame.draws.size
    val pages = linkedMapOf<MirPixels, MutableList<MirGraphicsQuad>>()
    for (icon in icons) {
        if (remaining <= 0) break
        val image = icon.image
        if (image !in images) {
            val cost = (image.preview ?: image).rgba.size
            if (images.size >= MAX_RASTER_TEXTURES || bytes + cost > MAX_RASTER_UPLOAD_BYTES) continue
            images.add(image)
            bytes += cost
        }
        pages.getOrPut(image) { mutableListOf() }.add(icon)
        remaining--
    }
    return named.insertVectors(at + named.frame.draws.size - frame.draws.size, pages.values.flatten())
}
