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
import kotlin.math.pow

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

internal fun OfflineCoverage.mirPyramid(level: Int? = null, region: Int = 0): TilePyramid? {
    if (tileWidth != tileHeight) return null
    val base = level ?: levels.firstOrNull() ?: return null
    return tileWindow(base, region)?.pyramid(ZoomRange(base, level ?: levels.last()), tileWidth)
}

internal fun offlinePyramid(layer: PackageLayer, level: Int, region: Int = 0): TilePyramid? {
    if (level !in 0..52 || level !in layer.zoomRange.min..layer.zoomRange.max ||
        (layer.zoomLevels.isNotEmpty() && level !in layer.zoomLevels) ||
        layer.coordinateSystem != CoordinateSystemId.WebMercator || layer.tileWidth != layer.tileHeight) return null
    val bounds = WebMercator.splitBounds(layer.bounds)?.getOrNull(region) ?: return null
    return bounds.tileWindow(level)?.pyramid(ZoomRange(level, level), layer.tileWidth)?.takeIf { it.engineSize() != null }
}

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

internal fun referenceLevelForHandoff(
    layer: PackageLayer,
    region: Int,
    levels: List<Int>,
    layout: androidx.compose.ui.unit.IntSize,
    wantedScale: (TilePyramid) -> Double,
): Int? {
    var nearest: Int? = null
    var bestRatio = Double.POSITIVE_INFINITY
    for (level in levels) {
        val candidate = offlinePyramid(layer, level, region) ?: continue
        val minimum = candidate.explicitMinimumScale()
        val maximum = candidate.referenceHandoffMax(layout, minimum) ?: continue
        val wanted = wantedScale(candidate)
        val ratio = maxOf(minimum / wanted, wanted / maximum, 1.0)
        if (ratio == 1.0) return level
        if (ratio < bestRatio) {
            nearest = level
            bestRatio = ratio
        }
    }
    return nearest
}

internal fun TilePyramid.referenceHandoffMax(layout: androidx.compose.ui.unit.IntSize, minimum: Double): Double? {
    val (width, height) = engineSize() ?: return null
    val fit = minOf(layout.width.toDouble() / width, layout.height.toDouble() / height)
    val safe = (Int.MAX_VALUE.toDouble() - maxOf(layout.width, layout.height)) / maxOf(width, height)
    val maximum = minOf(maxOf(2.0, minimum * fit), safe)
    return (maximum / fit).takeIf { minimum * fit <= maximum }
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
