/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.tiles.VectorDetailSource
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.PackageLayer
import bes.max.bmaps.domain.mapbuilder.model.isDownloadedVector
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

internal data class OfflineTileWindow(val columns: LongRange, val rows: LongRange)

internal class OfflineCoverage(
    val levels: List<Int>,
    val regions: List<BoundingBox>,
    val tileWidth: Int,
    val tileHeight: Int,
    val detail: Boolean = false,
) {
    fun displayLevels(): Set<Int> = if (detail) {
        levels.toSet() + (levels.last() + 1..levels.last() + VectorDetailSource.EXTRA_LEVELS)
    } else levels.toSet()

    fun tileWindow(level: Int, region: Int = 0): OfflineTileWindow? {
        if (level !in levels) return null
        return regions.getOrNull(region)?.tileWindow(level)
    }
}

internal fun List<PackageLayer>.supportsVectorDetail(): Boolean =
    singleOrNull { it.visible && it.opacity > 0 }?.isDownloadedVector == true

internal fun offlineCoverage(layer: PackageLayer, detail: Boolean = layer.isDownloadedVector): OfflineCoverage? {
    if (layer.coordinateSystem != CoordinateSystemId.WebMercator || layer.tileWidth <= 0 || layer.tileHeight <= 0) {
        return null
    }
    val range = layer.zoomRange.min..layer.zoomRange.max
    if (range.isEmpty() || range.first < 0 || range.last > 52 || layer.zoomLevels.any { it !in range }) return null
    val regions = WebMercator.splitBounds(layer.bounds) ?: return null
    val levels = if (layer.zoomLevels.isEmpty()) range.toList() else layer.zoomLevels.sorted()
    return OfflineCoverage(levels, regions, layer.tileWidth, layer.tileHeight, detail)
}

internal fun offlineAutomaticPyramid(layer: PackageLayer, region: Int = 0): TilePyramid? =
    offlineCoverage(layer)?.mirPyramid(region = region)

internal fun OfflineCoverage.mirPyramid(level: Int? = null, region: Int = 0): TilePyramid? {
    if (tileWidth != tileHeight) return null
    val base = level ?: levels.firstOrNull() ?: return null
    val pyramid = tileWindow(base, region)?.pyramid(ZoomRange(base, level ?: displayLevels().max()), tileWidth) ?: return null
    if (!detail || level != null || base == levels.last()) return pyramid
    val fine = tileWindow(levels.last(), region) ?: return null
    val factor = 1L shl (levels.last() - base)
    fun x(column: Long) = (column - pyramid.originColumn * factor).toDouble() / (pyramid.columns * factor)
    fun y(row: Long) = (row - pyramid.originRow * factor).toDouble() / (pyramid.rows * factor)
    return pyramid.copy(contentBounds = MapWindow(
        x(fine.columns.first), y(fine.rows.first), x(fine.columns.last + 1), y(fine.rows.last + 1),
    ))
}

internal fun offlinePyramid(layer: PackageLayer, level: Int, region: Int = 0): TilePyramid? =
    offlineCoverage(layer)?.mirPyramid(level, region)

private fun OfflineTileWindow.pyramid(levels: ZoomRange, tileSize: Int): TilePyramid? {
    val width = columns.last - columns.first + 1
    val height = rows.last - rows.first + 1
    if (width > Int.MAX_VALUE || height > Int.MAX_VALUE || tileSize !in 1..4096) return null
    return TilePyramid(levels, columns.first, rows.first, width.toInt(), height.toInt(), tileSize)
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

internal fun TilePyramid.retainOfflineViewport(previous: TilePyramid, viewport: MapViewport, minimumScale: Double): MapViewport {
    // At high source levels adding a sub-tile center to an absolute XYZ origin can round it away.
    val commonLevel = maxOf(previous.levels.min, levels.min)
    val previousShift = commonLevel - previous.levels.min
    val nextShift = commonLevel - levels.min
    val previousUnit = (1L shl previousShift).toDouble()
    val nextUnit = (1L shl nextShift).toDouble()
    fun axis(center: Double, oldOrigin: Long, newOrigin: Long, oldSize: Int, newSize: Int): Double {
        val offset = (oldOrigin shl previousShift) - (newOrigin shl nextShift)
        return ((offset + center * oldSize * previousUnit) / (newSize * nextUnit)).coerceIn(0.0, 1.0)
    }
    return MapViewport(MapPoint(
        axis(viewport.center.x, previous.originColumn, originColumn, previous.columns, columns),
        axis(viewport.center.y, previous.originRow, originRow, previous.rows, rows),
    ), (viewport.scale * (columns * nextUnit) / (previous.columns * previousUnit)).coerceAtLeast(minimumScale), viewport.rotation)
}

internal fun TilePyramid.offlineRendererViewport(camera: MapCameraSnapshot, minimumScale: Double): MapViewport {
    val centered = retainOfflineViewport(camera.pyramid, camera.viewport, minimumScale)
    val pixelsPerTile = camera.fitScale * camera.viewport.scale * camera.pyramid.tileSize *
        2.0.pow(camera.pyramid.levels.max - levels.min)
    val fittedTile = minOf(camera.layout.width.toDouble() / columns, camera.layout.height.toDouble() / rows)
    return centered.copy(scale = (pixelsPerTile / fittedTile).coerceAtLeast(minimumScale))
}

internal fun TilePyramid.explicitMinimumScale(): Double = maxOf(1.0, maxOf(columns, rows) / 8.0)

internal fun alignedLayers(layers: List<PackageLayer>): Boolean {
    val root = layers.firstOrNull() ?: return false
    fun PackageLayer.levels() = zoomLevels.ifEmpty { (zoomRange.min..zoomRange.max).toSet() }
    return layers.all {
        ((it.content.kind == TileContentKind.RASTER && it.content.rasterFormats.isNotEmpty() && it.content.vectorStyle == null) ||
            (it.content.isBasicVector && it.tileWidth == 512)) &&
            it.bounds == root.bounds && it.coordinateSystem == CoordinateSystemId.WebMercator &&
            it.tileWidth > 0 && it.tileWidth == root.tileWidth && it.tileHeight == root.tileWidth &&
            it.zoomRange == root.zoomRange && it.levels() == root.levels() &&
            it.opacity.isFinite() && it.opacity in 0.0..1.0
    }
}
