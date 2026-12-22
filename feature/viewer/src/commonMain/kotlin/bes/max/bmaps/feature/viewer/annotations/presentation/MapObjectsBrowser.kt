/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.screenPosition
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.feature.viewer.activity.presentation.TrackMapLayer
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.max
import kotlin.math.min

@Immutable
internal data class BrowserObject(
    val id: String,
    val name: String,
    val kind: AnnotationKind,
    val inView: Boolean,
    val route: MapRouteItem? = null,
    val linePoints: Int? = null,
) {
    val key get() = if (route == null) "object/$id" else "route/$id"
}

internal fun List<BrowserObject>.filteredObjects(kind: AnnotationKind?, query: String, nearby: Boolean): List<BrowserObject> {
    val term = query.trim()
    return filter { (kind == null || it.kind == kind) && (!nearby || it.inView) && it.name.contains(term, ignoreCase = true) }
}

internal fun AnnotationEditorState.browserObjects(objects: MapObjectsState, camera: MapCameraSnapshot?) = buildList {
    for (item in source) {
        val projection = camera?.let { projectAnnotation(item, it.pyramid) }
        val visible = camera != null && projection != null && camera.layout.intersectsObject(
            (projection.path?.points ?: listOf(projection.anchor)).map { camera.screenPosition(it) },
            item.kind == AnnotationKind.POLYGON,
        )
        add(BrowserObject(item.id, item.name, item.kind, visible,
            linePoints = item.coordinates.size.takeIf { item.kind == AnnotationKind.LINE }))
    }
    val visibleRoutes = if (camera == null) emptySet() else objects.mapLines.asSequence().filter { line ->
        TrackMapLayer.objectPaths(listOf(line), camera.pyramid).any { path ->
            camera.layout.intersectsObject(path.points.map { camera.screenPosition(it) }, false)
        }
    }.map { it.id.substringBefore('~') }.toSet()
    for (route in objects.catalogRoutes) {
        add(BrowserObject(route.id, route.name, AnnotationKind.LINE, route.id in visibleRoutes, route))
    }
}.toImmutableList()

internal fun IntSize.intersectsObject(points: List<Offset>, closed: Boolean): Boolean {
    if (width <= 0 || height <= 0 || points.isEmpty()) return false
    var a = if (closed) points.last() else points.first()
    var containsOrigin = false
    for (b in points) {
        if (b.x >= 0 && b.x <= width && b.y >= 0 && b.y <= height) return true
        if (a != b && crossesView(a, b)) return true
        if (closed && (a.y > 0) != (b.y > 0) && a.x - a.y * (b.x - a.x) / (b.y - a.y) > 0) {
            containsOrigin = !containsOrigin
        }
        a = b
    }
    return containsOrigin
}

private fun IntSize.crossesView(a: Offset, b: Offset): Boolean {
    var start = 0f
    var end = 1f
    fun clip(origin: Float, delta: Float, limit: Int): Boolean {
        if (delta == 0f) return origin >= 0 && origin <= limit
        val first = -origin / delta
        val last = (limit - origin) / delta
        start = max(start, min(first, last))
        end = min(end, max(first, last))
        return start <= end
    }
    return clip(a.x, b.x - a.x, width) && clip(a.y, b.y - a.y, height)
}
