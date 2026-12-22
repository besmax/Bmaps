/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapPath
import androidx.compose.ui.graphics.Color
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atanh
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

internal const val MAX_CLUSTER_OBJECTS = 1000
private const val CLUSTER_DISTANCE_DP = 64.0

internal sealed interface AnnotationHit {
    val revision: Long
    data class Object(val id: String, override val revision: Long = 0) : AnnotationHit
    data class Cluster(val ids: List<String>, override val revision: Long = 0) : AnnotationHit
    data class Vertex(val index: Int, override val revision: Long = 0) : AnnotationHit
}

internal fun objectOverlayId(id: String) = "object:${id.length}:$id"
internal fun clusterOverlayId(ids: List<String>) = "cluster:" + ids.sorted().joinToString("") { "${it.length}:$it" }

internal data class ProjectedAnnotation(
    val value: Annotation,
    val anchor: MapPoint,
    val bounds: MapWindow,
    val marker: MapMarker? = null,
    val path: MapPath? = null,
)

internal fun TilePyramid.annotationPosition(coordinate: GeographicCoordinate): MapPoint {
    val side = (1L shl levels.min).toDouble()
    // Subtract the tile origin before adding fractional offsets around the prime meridian and equator.
    val step = 360.0 / side
    val delta = originColumn - side / 2
    // Each product remains exact through level 52 even at the date line.
    val high = (delta.toLong() / 64) * 64
    val column = ((coordinate.longitude - high * step) - (delta - high) * step) / step
    val latitude = coordinate.latitude.coerceIn(-WebMercator.MAX_LATITUDE, WebMercator.MAX_LATITUDE)
    val row = when (latitude) {
        WebMercator.MAX_LATITUDE -> -originRow.toDouble()
        -WebMercator.MAX_LATITUDE -> side - originRow
        else -> (side / 2 - originRow) - asinh(tan(latitude * (PI / 180))) * (side / (2 * PI))
    }
    return MapPoint(column / columns, row / rows)
}

internal fun projectAnnotation(value: Annotation, pyramid: TilePyramid, selected: Boolean = false): ProjectedAnnotation? {
    if (pyramid.levels.min > 52 || value.coordinates.isEmpty()) return null
    val color = Color((0xFF000000L or value.color.removePrefix("#").toLong(16)).toInt())
    val id = objectOverlayId(value.id)
    val z = if (selected) 2f else 0f
    if (value.kind == AnnotationKind.MARKER) {
        val coordinate = value.coordinates.first()
        if (coordinate.latitude !in -WebMercator.MAX_LATITUDE..WebMercator.MAX_LATITUDE ||
            coordinate.longitude !in -180.0..180.0) return null
        val point = pyramid.annotationPosition(coordinate).takeIf { it.isValid } ?: return null
        return ProjectedAnnotation(value, point, MapWindow(point.x, point.y, point.x, point.y),
            marker = MapMarker(id, point, value.icon, color, value.name, anchor = MapMarkerAnchor.CENTER, zIndex = z))
    }
    val points = value.coordinates.map(pyramid::annotationPosition)
    if (points.any { !it.x.isFinite() || !it.y.isFinite() }) return null
    val bounds = MapWindow(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    if (!bounds.intersects(MapWindow(0.0, 0.0, 1.0, 1.0))) return null
    val closed = value.kind == AnnotationKind.POLYGON && points.size >= 3
    return ProjectedAnnotation(value, MapPoint((bounds.left + bounds.right) / 2, (bounds.top + bounds.bottom) / 2), bounds,
        path = MapPath(id, if (closed) points + points.first() else points, color, closed, z))
}

internal data class AnnotationGroup(val members: List<ProjectedAnnotation>) {
    val ids = members.map { it.value.id }
}

private data class GeographicExtent(val west: Double, val east: Double, val south: Double, val north: Double) {
    companion object {
        fun of(item: ProjectedAnnotation): GeographicExtent {
            val points = item.value.coordinates
            if (item.marker != null) {
                val (latitude, longitude) = points.first()
                return GeographicExtent(longitude, longitude, latitude, latitude)
            }
            return GeographicExtent(points.minOf { it.longitude }, points.maxOf { it.longitude },
                points.minOf { it.latitude }.coerceIn(-WebMercator.MAX_LATITUDE, WebMercator.MAX_LATITUDE),
                points.maxOf { it.latitude }.coerceIn(-WebMercator.MAX_LATITUDE, WebMercator.MAX_LATITUDE))
        }
    }
}

// Difference of Mercator northings in world units, retaining closely spaced latitudes.
private fun mercatorSpan(south: Double, north: Double): Double =
    atanh(sin((north - south) * (PI / 360)) / cos((north + south) * (PI / 360))) / PI

internal class AnnotationClusterer(
    values: List<Annotation>,
    private val pyramid: TilePyramid,
    visibleKinds: Set<AnnotationKind>,
    private val selectedId: String?,
) {
    private val projected = values.filter { it.kind in visibleKinds }.sortedBy { it.id }
        .mapNotNull { projectAnnotation(it, pyramid, it.id == selectedId) }

    private inner class Node(val members: List<ProjectedAnnotation>) {
        private val west = members.minOf { extents.getValue(it.value.id).west }
        private val north = members.maxOf { extents.getValue(it.value.id).north }
        val width = (members.maxOf { extents.getValue(it.value.id).east } - west) / 360
        val height = mercatorSpan(members.minOf { extents.getValue(it.value.id).south }, north)

        val children: List<Node> = if (members.size == 1) emptyList() else {
            val centers = members.associate { item ->
                val extent = extents.getValue(item.value.id)
                item.value.id to MapPoint(((extent.west - west) + (extent.east - west)) / 720,
                    (mercatorSpan(extent.north, north) + mercatorSpan(extent.south, north)) / 2)
            }
            val horizontal = centers.values.maxOf { it.x } - centers.values.minOf { it.x } >=
                centers.values.maxOf { it.y } - centers.values.minOf { it.y }
            fun axis(item: ProjectedAnnotation): Double {
                val center = centers.getValue(item.value.id)
                return if (horizontal) center.x else center.y
            }
            val ordered = members.sortedWith(compareBy<ProjectedAnnotation>(::axis).thenBy { it.value.id })
            val middle = ordered.size / 2
            val split = (1 until ordered.size).filter { index ->
                axis(ordered[index - 1]) != axis(ordered[index])
            }.minByOrNull { kotlin.math.abs(it - middle) } ?: middle
            listOf(Node(ordered.take(split)), Node(ordered.drop(split)))
        }
    }

    private val candidates = projected.filter { it.value.id != selectedId &&
        it.bounds.left >= 0 && it.bounds.top >= 0 && it.bounds.right <= 1 && it.bounds.bottom <= 1 }
    private val candidateIds = candidates.map { it.value.id }.toSet()
    private val ungrouped = projected.filter { it.value.id !in candidateIds }
    private val extents = candidates.associate { it.value.id to GeographicExtent.of(it) }
    private val tree = candidates.takeIf { it.isNotEmpty() }?.let { Node(it) }

    fun groups(camera: MapCameraSnapshot, density: Float, checkActive: () -> Unit = {}): List<AnnotationGroup> {
        val pixels = pixels(camera) ?: return projected.map { AnnotationGroup(listOf(it)) }
        if (!density.isFinite() || density <= 0 || tree == null) return projected.map { AnnotationGroup(listOf(it)) }
        val threshold = CLUSTER_DISTANCE_DP * density
        val result = ungrouped.mapTo(mutableListOf()) { AnnotationGroup(listOf(it)) }
        fun collect(node: Node) {
            checkActive()
            val diagonal = hypot(node.width * pixels, node.height * pixels)
            if (node.children.isEmpty() || diagonal <= threshold) {
                result += AnnotationGroup(node.members.sortedBy { it.value.id })
            } else {
                node.children.forEach(::collect)
            }
        }
        collect(tree)
        return result.sortedBy { it.ids.first() }
    }

    fun render(groups: List<AnnotationGroup>, revision: Long = 0): AnnotationOverlays {
        val markers = mutableListOf<MapMarker>(); val paths = mutableListOf<MapPath>()
        val targets = mutableMapOf<String, AnnotationHit>()
        for (group in groups) {
            if (group.members.size == 1) {
                group.members.forEach { item ->
                    item.marker?.let(markers::add); item.path?.let(paths::add)
                    targets[objectOverlayId(item.value.id)] = AnnotationHit.Object(item.value.id, revision)
                }
                continue
            }
            val origin = group.members.first().anchor
            val anchor = MapPoint(origin.x + group.members.sumOf { it.anchor.x - origin.x } / group.members.size,
                origin.y + group.members.sumOf { it.anchor.y - origin.y } / group.members.size)
            val id = clusterOverlayId(group.ids)
            markers += MapMarker(id, anchor, "", Color.Unspecified, group.ids.size.toString(), MapMarkerAnchor.CENTER, 1f)
            targets[id] = AnnotationHit.Cluster(group.ids, revision)
        }
        return AnnotationOverlays(markers, paths, targets)
    }

    fun splittingScale(ids: List<String>, camera: MapCameraSnapshot, density: Float, checkActive: () -> Unit = {}): Double? {
        if (ids.size < 2 || !camera.zoomEnabled || pixels(camera) == null ||
            camera.maxScale <= camera.viewport.scale * (1 + 1e-6)) return null
        if (!projected.map { it.value.id }.containsAll(ids)) return null
        fun split(scale: Double): Boolean {
            checkActive()
            return groups(camera.copy(viewport = camera.viewport.copy(scale = scale)), density, checkActive)
                .none { it.ids.containsAll(ids) }
        }
        if (!split(camera.maxScale)) return null
        var low = camera.viewport.scale; var high = camera.maxScale
        repeat(24) {
            val middle = low + (high - low) / 2
            if (split(middle)) high = middle else low = middle
        }
        val target = min(camera.maxScale, max(camera.viewport.scale * 1.5, high * 1.05))
        return target.takeIf(::split)
    }

    fun focus(ids: List<String>, badge: MapPoint, camera: MapCameraSnapshot): MapPoint {
        if (pixels(camera) == null) return badge
        return projected.filter { it.value.id in ids }.minByOrNull {
            hypot((it.anchor.x - badge.x) * pyramid.columns, (it.anchor.y - badge.y) * pyramid.rows)
        }?.anchor ?: badge
    }

    private fun pixels(camera: MapCameraSnapshot): Double? {
        if (camera.pyramid != pyramid) return null
        val scale = camera.fitScale * camera.viewport.scale
        return (2.0.pow(pyramid.levels.max) * pyramid.tileSize * scale).takeIf { it.isFinite() && it > 0 }
    }
}

private fun MapWindow.intersects(other: MapWindow) = right >= other.left && left <= other.right && bottom >= other.top && top <= other.bottom
