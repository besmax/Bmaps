/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.PackageLayer
import kotlin.math.ceil
import kotlin.math.floor

internal data class OfflineTileWindow(val columns: LongRange, val rows: LongRange)

internal class OfflineCoverage(
    val levels: List<Int>,
    val regions: List<BoundingBox>,
    val tileWidth: Int,
    val tileHeight: Int,
) {
    fun tileWindow(level: Int, region: Int = 0): OfflineTileWindow? {
        if (level !in levels) return null
        return regions.getOrNull(region)?.tileWindow(level)
    }
}

internal fun offlineCoverage(layer: PackageLayer): OfflineCoverage? {
    if (layer.coordinateSystem != CoordinateSystemId.WebMercator || layer.tileWidth <= 0 || layer.tileHeight <= 0) {
        return null
    }
    val range = layer.zoomRange.min..layer.zoomRange.max
    if (range.isEmpty() || range.first < 0 || range.last > 52 || layer.zoomLevels.any { it !in range }) return null
    val regions = WebMercator.splitBounds(layer.bounds) ?: return null
    val levels = if (layer.zoomLevels.isEmpty()) range.toList() else layer.zoomLevels.sorted()
    return OfflineCoverage(levels, regions, layer.tileWidth, layer.tileHeight)
}

internal fun offlineAutomaticPyramid(layer: PackageLayer, region: Int = 0): TilePyramid? {
    val levels = layer.zoomLevels.ifEmpty { (layer.zoomRange.min..layer.zoomRange.max).toSet() }.sorted()
    if (levels.isEmpty() || levels.zipWithNext().any { (a, b) -> b != a + 1 }) return null
    return offlinePyramid(layer, levels.first(), region)?.copy(levels = ZoomRange(levels.first(), levels.last()))
        ?.takeIf { it.engineSize() != null }
}

internal fun offlinePyramid(layer: PackageLayer, level: Int, region: Int = 0): TilePyramid? {
    if (level !in 0..52 || level !in layer.zoomRange.min..layer.zoomRange.max ||
        (layer.zoomLevels.isNotEmpty() && level !in layer.zoomLevels) ||
        layer.coordinateSystem != CoordinateSystemId.WebMercator || layer.tileWidth != layer.tileHeight) return null
    val bounds = WebMercator.splitBounds(layer.bounds)?.getOrNull(region) ?: return null
    val window = bounds.tileWindow(level) ?: return null
    val columns = window.columns.last - window.columns.first + 1
    val rows = window.rows.last - window.rows.first + 1
    if (columns > Int.MAX_VALUE || rows > Int.MAX_VALUE) return null
    return TilePyramid(
        ZoomRange(level, level), window.columns.first, window.rows.first, columns.toInt(), rows.toInt(), layer.tileWidth,
    ).takeIf { it.engineSize() != null }
}

private fun BoundingBox.tileWindow(level: Int): OfflineTileWindow? {
    val northWest = WebMercator.normalized(GeographicCoordinate(north, west)) ?: return null
    val southEast = WebMercator.normalized(GeographicCoordinate(south, east)) ?: return null
    val side = 1L shl level
    val columns = floor(northWest.x * side).toLong() until ceil(southEast.x * side).toLong()
    val rows = floor(northWest.y * side).toLong() until ceil(southEast.y * side).toLong()
    if (columns.isEmpty() || rows.isEmpty()) return null
    return OfflineTileWindow(columns, rows)
}

internal fun offlineInitialViewport(layer: PackageLayer, region: Int, pyramid: TilePyramid, minimumScale: Double): MapViewport {
    val bounds = requireNotNull(WebMercator.splitBounds(layer.bounds))[region]
    val northWest = requireNotNull(WebMercator.normalized(GeographicCoordinate(bounds.north, bounds.west)))
    val southEast = requireNotNull(WebMercator.normalized(GeographicCoordinate(bounds.south, bounds.east)))
    val side = (1L shl pyramid.levels.min).toDouble()
    val center = MapPoint(((northWest.x + southEast.x) / 2 * side - pyramid.originColumn) / pyramid.columns,
        ((northWest.y + southEast.y) / 2 * side - pyramid.originRow) / pyramid.rows)
    val extent = maxOf((southEast.x - northWest.x) * side / pyramid.columns,
        (southEast.y - northWest.y) * side / pyramid.rows)
    val detailScale = maxOf(1.0, (1L shl (pyramid.levels.max - pyramid.levels.min)) * maxOf(pyramid.columns, pyramid.rows) / 4.0)
    return MapViewport(center, (1.0 / extent).coerceIn(minimumScale, maxOf(minimumScale, detailScale)))
}

internal fun alignedLayers(layers: List<PackageLayer>): Boolean {
    val root = layers.firstOrNull() ?: return false
    fun PackageLayer.levels() = zoomLevels.ifEmpty { (zoomRange.min..zoomRange.max).toSet() }
    return layers.all {
        it.content.kind == TileContentKind.RASTER && it.content.rasterFormats.isNotEmpty() &&
            it.bounds == root.bounds && it.coordinateSystem == CoordinateSystemId.WebMercator &&
            it.tileWidth > 0 && it.tileWidth == root.tileWidth && it.tileHeight == root.tileWidth &&
            it.zoomRange == root.zoomRange && it.levels() == root.levels() &&
            it.opacity.isFinite() && it.opacity in 0.0..1.0
    }
}
