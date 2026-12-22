/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.elevation.PackageElevation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.repository.OpenedPackage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.*

internal class SurfaceExtent(val pyramid: TilePyramid, val bounds: MapWindow) {
    private val latitude = requireNotNull(pyramid.coordinateAt(MapPoint(
        (bounds.left+bounds.right)/2, (bounds.top+bounds.bottom)/2,
    ))).latitude
    private val span = 2*WebMercator.extent*cos(latitude*PI/180)/2.0.pow(pyramid.levels.min)
    val width = span*pyramid.columns*(bounds.right-bounds.left)
    val height = span*pyramid.rows*(bounds.bottom-bounds.top)

    fun field(columns: Int, rows: Int, heights: FloatArray, route: List<MapPoint>) =
        FieldTerrain(width, heights, emptyList(), route, columns, rows, height, bounds)
}

internal fun SurfaceExtent.route(coordinates: List<GeographicCoordinate>): List<MapPoint> {
    val result = mutableListOf<MapPoint>()
    for (coordinate in coordinates) {
        val point = pyramid.positionOf(coordinate) ?: return emptyList()
        val local = MapPoint((point.x-bounds.left)/(bounds.right-bounds.left),
            (point.y-bounds.top)/(bounds.bottom-bounds.top))
        if (!local.isValid) return emptyList()
        val last = result.lastOrNull()
        if (last == null) {
            result.add(local)
            continue
        }
        val dx = local.x-last.x
        val dy = local.y-last.y
        if (hypot(dx,dy) < 1e-10) continue
        val steps = ceil(max(abs(dx),abs(dy))*128).toInt().coerceAtLeast(1)
        for (i in 1..steps) result.add(if (i == steps) local else MapPoint(last.x+dx*i/steps,last.y+dy*i/steps))
        if (result.size > 200000) return emptyList()
    }
    if (result.size < 2) return emptyList()
    if (result.size <= 512) return result
    return List(512) { result[it*result.lastIndex/511] }.fold(mutableListOf<MapPoint>()) { points, point ->
        if (points.lastOrNull() != point) points.add(point)
        points
    }.takeIf { it.size >= 2 }.orEmpty()
}

internal suspend fun SurfaceExtent.sample(
    route: List<MapPoint>,
    elevation: suspend (GeographicCoordinate) -> PackageElevation,
): FieldTerrain {
    val longer = max(width,height)
    fun count(length: Double) = 1 + (48*length/longer).roundToInt().coerceIn(2,48)
    val columns = count(width)
    val rows = count(height)
    val values = DoubleArray(columns*rows)
    var reference: String? = null
    fun plane() = FieldTerrain(width, FloatArray(4), emptyList(), route, 2,2,height,bounds,hasElevation = false)
    for (index in values.indices) {
        currentCoroutineContext().ensureActive()
        val x = bounds.left + (bounds.right-bounds.left)*(index%columns)/(columns-1)
        val y = bounds.top + (bounds.bottom-bounds.top)*(index/columns)/(rows-1)
        val coordinate = pyramid.coordinateAt(MapPoint(x,y)) ?: return plane()
        val value = elevation(coordinate) as? PackageElevation.Value ?: return plane()
        if (value.meters !in -12000.0..10000.0 || reference != null && reference != value.verticalReference) return plane()
        reference = value.verticalReference
        values[index] = value.meters
    }
    val datum = values[(rows/2)*columns + columns/2]
    val heights = FloatArray(values.size) { (values[it]-datum).toFloat() }
    if (heights.any { it !in -10000f..10000f }) return plane()
    return field(columns,rows,heights,route)
}

internal suspend fun OpenedPackage.surface(
    pyramid: TilePyramid,
    region: BoundingBox,
    annotations: AnnotationRepository?,
): FieldTerrain = withContext(Dispatchers.IO) {
    val nw = pyramid.positionOf(GeographicCoordinate(region.north,region.west))
    val se = pyramid.positionOf(GeographicCoordinate(region.south,region.east))
    val bounds = if (nw != null && se != null && nw.x < se.x && nw.y < se.y)
        MapWindow(nw.x,nw.y,se.x,se.y) else pyramid.contentBounds ?: MapWindow(0.0,0.0,1.0,1.0)
    val extent = SurfaceExtent(pyramid, bounds)
    val route = annotations?.firstRoute(manifest.id, extent).orEmpty()
    extent.sample(route) { coordinate ->
        if (manifest.elevation == null) PackageElevation.Missing
        else elevation(coordinate.latitude, coordinate.longitude)
    }
}

private suspend fun AnnotationRepository.firstRoute(id: PackageId, extent: SurfaceExtent): List<MapPoint> {
    var cursor: String? = null
    do {
        currentCoroutineContext().ensureActive()
        val page = (annotations(id, after = cursor) as? PackageResult.Success)?.value ?: break
        for (item in page.items) {
            if (item.kind != AnnotationKind.LINE) continue
            val path = extent.route(item.coordinates)
            if (path.isNotEmpty()) return path
        }
        if (cursor == page.nextCursor) break
        cursor = page.nextCursor
    } while (cursor != null)
    return emptyList()
}
