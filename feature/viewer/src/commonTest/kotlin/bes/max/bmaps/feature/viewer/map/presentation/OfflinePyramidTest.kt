/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.tiles.worldViewport
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.LayerId
import bes.max.bmaps.domain.mapbuilder.model.PackageAsset
import bes.max.bmaps.domain.mapbuilder.model.PackageLayer
import kotlin.test.*

class OfflinePyramidTest {
    @Test fun denseBoundaryUsesTheFinestSavedTileGridEvenWhenLevelsAreSparse() {
        val box = BoundingBox(12.49, 41.89, 12.50, 41.90)
        val coverage = OfflineCoverage(listOf(9, 14), listOf(box), 512, 512, detail = true)
        val pyramid = assertNotNull(coverage.mirPyramid())
        val fine = assertNotNull(coverage.tileWindow(14))
        val bounds = assertNotNull(pyramid.contentBounds)
        assertEquals(fine.columns.first.toDouble(), (pyramid.originColumn + bounds.left * pyramid.columns) * 32)
        assertEquals((fine.rows.last + 1).toDouble(), (pyramid.originRow + bounds.bottom * pyramid.rows) * 32)
        assertTrue(bounds.right - bounds.left < 1.0)
        assertNull(coverage.mirPyramid(9)?.contentBounds)
        assertNull(OfflineCoverage(listOf(9, 14), listOf(box), 256, 256).mirPyramid()?.contentBounds)
    }

    @Test fun downloadedVectorKeepsSourceCoverageAndExtendsOnlyTheDisplayGrid() {
        val provider = bes.max.bmaps.domain.providers.BuiltInProviders.openFreeMap
        val base = layer(BoundingBox(12.49, 41.89, 12.50, 41.90), ZoomRange(12, 14)).copy(
            source = bes.max.bmaps.domain.providers.BuiltInProviders.openFreeMapId,
            content = provider.styles.single().content, tileWidth = 512, tileHeight = 512,
            zoomLevels = setOf(12, 14),
        )
        val overlay = layer(base.bounds, base.zoomRange)
        assertTrue(listOf(base, overlay.copy(visible = false)).supportsVectorDetail())
        assertTrue(listOf(base, overlay.copy(opacity = 0.0)).supportsVectorDetail())
        assertFalse(listOf(base, overlay).supportsVectorDetail())
        assertFalse(listOf(base.copy(visible = false)).supportsVectorDetail())
        assertEquals(14, offlineCoverage(base, detail = false)?.mirPyramid()?.levels?.max)
        val coverage = requireNotNull(offlineCoverage(base))
        assertEquals(listOf(12, 14), coverage.levels)
        assertEquals(ZoomRange(12, 17), coverage.mirPyramid()?.levels)
        assertEquals(setOf(12, 14, 15, 16, 17), coverage.displayLevels())
        assertEquals(ZoomRange(12, 12), coverage.mirPyramid(12)?.levels)
    }

    @Test fun regionalLevelsBeyondEighteenKeepAbsoluteTileAddresses() {
        val bounds = assertNotNull(WebMercator.tileBounds(TileKey(23, 4_194_304, 4_194_304)))
        val pyramid = assertNotNull(offlinePyramid(layer(bounds, ZoomRange(23, 23)), 23))
        assertEquals(TileKey(23, 4_194_304, 4_194_304), pyramid.sourceKey(0, 0, 0))
        assertNotNull(pyramid.engineSize())
    }

    @Test fun automaticZoomDoesNotInventMissingLevelsOrTruncateOverflow() {
        val world = BoundingBox(-180.0, -WebMercator.MAX_LATITUDE, 180.0, WebMercator.MAX_LATITUDE)
        assertEquals(ZoomRange(0, 2), offlineAutomaticPyramid(layer(world, ZoomRange(0, 2)))?.levels)
        val sparse = layer(world, ZoomRange(0, 2)).copy(zoomLevels = setOf(0, 2))
        assertEquals(ZoomRange(0, 2), offlineAutomaticPyramid(sparse)?.levels)
        assertNull(offlinePyramid(sparse, 1))
        assertNotNull(offlinePyramid(sparse, 2))
        assertEquals(ZoomRange(0, 23), offlineAutomaticPyramid(layer(world, ZoomRange(0, 23)))?.levels)
    }

    @Test fun logicalCoverageKeepsSparseLevelsAndFitsEachAvailableLevelToPackageBounds() {
        val bounds = BoundingBox(0.0, -1.0, 1.0, 0.0)
        val layer = layer(bounds, ZoomRange(0, 10)).copy(zoomLevels = setOf(10, 0))
        val coverage = assertNotNull(offlineCoverage(layer))

        assertEquals(listOf(0, 10), coverage.levels)
        assertEquals(listOf(bounds), coverage.regions)
        assertEquals(0L..0L, assertNotNull(coverage.tileWindow(0)).columns)
        val detailed = assertNotNull(coverage.tileWindow(10))
        assertEquals(512L..514L, detailed.columns)
        assertEquals(512L..514L, detailed.rows)
        assertNull(coverage.tileWindow(1))
        assertNull(coverage.tileWindow(11))

        assertEquals(TilePyramid(ZoomRange(0, 10)), offlineAutomaticPyramid(layer))
        assertEquals(TilePyramid(ZoomRange(10, 10), 512, 512, 3, 3), offlinePyramid(layer, 10))
        assertEquals(TilePyramid(ZoomRange(0, 10)), offlineAutomaticPyramid(layer.copy(zoomLevels = emptySet())))
    }

    @Test fun logicalCoverageRetainsBothAntimeridianRegionsInSelectionOrder() {
        val layer = layer(BoundingBox(179.0, -1.0, -179.0, 1.0), ZoomRange(10, 10))
        val coverage = assertNotNull(offlineCoverage(layer))

        assertEquals(
            listOf(BoundingBox(179.0, -1.0, 180.0, 1.0), BoundingBox(-180.0, -1.0, -179.0, 1.0)),
            coverage.regions,
        )
        val firstRegion = assertNotNull(coverage.tileWindow(10, 0))
        val secondRegion = assertNotNull(coverage.tileWindow(10, 1))
        assertEquals(1021L..1023L, firstRegion.columns)
        assertEquals(0L..2L, secondRegion.columns)
        assertEquals(509L..514L, firstRegion.rows)
        assertEquals(firstRegion.rows, secondRegion.rows)
        assertNull(coverage.tileWindow(10, 2))
        assertNull(coverage.tileWindow(10, -1))
    }

    @Test fun logicalCoverageRetainsLevelsWithOversizedTileAndPixelExtents() {
        val world = BoundingBox(-180.0, -WebMercator.MAX_LATITUDE, 180.0, WebMercator.MAX_LATITUDE)
        val layer = layer(world, ZoomRange(0, 52))
        val coverage = assertNotNull(offlineCoverage(layer))

        assertEquals((0..52).toList(), coverage.levels)
        val pixelOverflow = assertNotNull(coverage.tileWindow(23))
        assertEquals(0L until (1L shl 23), pixelOverflow.columns)
        val tileOverflow = assertNotNull(coverage.tileWindow(52))
        assertEquals(0L until (1L shl 52), tileOverflow.columns)
        assertEquals(tileOverflow.columns, tileOverflow.rows)

        assertNotNull(offlinePyramid(layer, 0))
        assertEquals(1 shl 23, offlinePyramid(layer, 23)?.columns)
        assertNull(offlinePyramid(layer, 52))
        assertEquals(TilePyramid(ZoomRange(0, 52)), offlineAutomaticPyramid(layer))
    }

    @Test fun logicalCoverageKeepsRectangularTileDimensionsAndRejectsUnsupportedGeometry() {
        val layer = layer(BoundingBox(-10.0, -10.0, 10.0, 10.0), ZoomRange(0, 0))
            .copy(tileWidth = 512, tileHeight = 256)
        val coverage = assertNotNull(offlineCoverage(layer))

        assertEquals(512, coverage.tileWidth)
        assertEquals(256, coverage.tileHeight)
        assertNull(offlinePyramid(layer, 0))
        assertNull(offlineAutomaticPyramid(layer))
        assertNull(offlineCoverage(layer.copy(coordinateSystem = CoordinateSystemId.Wgs84)))
        assertNull(offlineCoverage(layer.copy(bounds = BoundingBox(0.0, -10.0, 0.0, 10.0))))
        assertNull(offlineCoverage(layer.copy(tileWidth = 0)))
    }

    @Test fun datelinePartsUseBothCanonicalEdgesWithoutAWorldSizedPyramid() {
        val layer = layer(BoundingBox(179.0, -1.0, -179.0, 1.0), ZoomRange(10, 10))
        val west = assertNotNull(offlinePyramid(layer, 10, 0))
        val east = assertNotNull(offlinePyramid(layer, 10, 1))
        assertTrue(west.originColumn > 1000)
        assertEquals(0L, east.originColumn)
        assertTrue(west.columns < 10 && east.columns < 10)
        assertNull(offlinePyramid(layer, 10, 2))
    }

    @Test fun initialViewportCentersTheDownloadedAreaWithinCoarseTiles() {
        val layer = layer(BoundingBox(30.0, 50.0, 31.0, 51.0), ZoomRange(0, 10))
        val pyramid = assertNotNull(offlineAutomaticPyramid(layer))
        val viewport = offlineInitialViewport(layer, 0, pyramid, 1.0)
        val world = pyramid.worldViewport(viewport)
        val coordinate = assertNotNull(WebMercator.geographic(world.center))
        assertEquals(30.5, coordinate.longitude, 0.000001)
        assertTrue(coordinate.latitude in 50.0..51.0)
        assertTrue(viewport.scale > 1.0)
    }

    @Test fun basicVectorIsVisibleButUnstyledContentIsRejected() {
        val content = TileContentDescriptor(TileContentKind.VECTOR, emptySet(), "basic-v1")
        val vector = layer(BoundingBox(-10.0, -10.0, 10.0, 10.0), ZoomRange(0, 2))
            .copy(tileWidth = 512, tileHeight = 512, content = content)
        assertTrue(alignedLayers(listOf(vector)))
        assertFalse(alignedLayers(listOf(vector.copy(content = content.copy(vectorStyle = null)))))
    }

    @Test fun compositionRejectsDifferentBoundsDimensionsAndZoomCoverage() {
        val base = layer(BoundingBox(-10.0, -10.0, 10.0, 10.0), ZoomRange(0, 2))
        val overlay = base.copy(id = LayerId("satellite"), tiles = PackageAsset("layers/satellite.mbtiles", 0))
        assertTrue(alignedLayers(listOf(base, overlay.copy(opacity = 0.4, visible = false))))
        assertFalse(alignedLayers(listOf(base, overlay.copy(bounds = BoundingBox(-9.0, -10.0, 10.0, 10.0)))))
        assertFalse(alignedLayers(listOf(base, overlay.copy(tileWidth = 512, tileHeight = 512))))
        assertFalse(alignedLayers(listOf(base, overlay.copy(zoomLevels = setOf(0, 2)))))
        assertFalse(alignedLayers(listOf(base, overlay.copy(coordinateSystem = CoordinateSystemId.Wgs84))))
        assertTrue(alignedLayers(listOf(base.copy(zoomLevels = setOf(0, 2)), overlay.copy(zoomLevels = setOf(0, 2)))))
    }

    @Test fun mirAutomaticUsesTheFirstDownloadedLevelsRegionAndKeepsSparseDetail() {
        val source = layer(BoundingBox(179.0, -1.0, -179.0, 1.0), ZoomRange(0, 52))
            .copy(zoomLevels = setOf(10, 23, 52))
        val coverage = assertNotNull(offlineCoverage(source))
        val west = assertNotNull(coverage.mirPyramid(region = 0))
        assertEquals(TilePyramid(ZoomRange(10, 52), 1021, 509, 3, 6), west)
        val east = assertNotNull(coverage.mirPyramid(region = 1))
        assertEquals(west.copy(originColumn = 0), east)
        assertNull(coverage.mirPyramid(region = 2))
        assertNull(coverage.mirPyramid(level = 11))
        val manual = assertNotNull(coverage.mirPyramid(level = 23, region = 1))
        val window = assertNotNull(coverage.tileWindow(23, 1))
        assertEquals(ZoomRange(23, 23), manual.levels)
        assertEquals(TileKey(23, window.columns.first, window.rows.first), manual.sourceKey(0, 0, 0))
        assertEquals(west, offlineAutomaticPyramid(source))
    }

    @Test fun mirExplicitLevelCanExceedIntPixelDimensionsUntilTileCountsOverflow() {
        val world = BoundingBox(-180.0, -WebMercator.MAX_LATITUDE, 180.0, WebMercator.MAX_LATITUDE)
        val source = layer(world, ZoomRange(30, 52)).copy(zoomLevels = setOf(30, 31, 52))
        val coverage = assertNotNull(offlineCoverage(source))
        val manual = assertNotNull(coverage.mirPyramid(level = 30))
        assertEquals(1 shl 30, manual.columns)
        assertEquals(manual.columns, manual.rows)
        assertNull(manual.engineSize())
        assertNull(coverage.mirPyramid(level = 31))
        assertEquals(manual.copy(levels = ZoomRange(30, 52)), coverage.mirPyramid())
    }

    @Test fun switchingToAnExplicitLevelRetainsSubTileUserViewportAtHighOrigins() {
        val origin = 1L shl 50
        val automatic = TilePyramid(ZoomRange(51, 52), origin, origin, 2, 2)
        val explicit = TilePyramid(ZoomRange(52, 52), origin * 2 + 1, origin * 2, 3, 4)
        val viewport = MapViewport(MapPoint(0.28125, 0.53125), 8.0)
        val adjusted = explicit.retainOfflineViewport(automatic, viewport, 1.0)
        assertEquals(0.125 / 3, adjusted.center.x, 1e-14)
        assertEquals(0.53125, adjusted.center.y)
        assertEquals(6.0, adjusted.scale)
        assertEquals(viewport, automatic.retainOfflineViewport(explicit, adjusted, 1.0))
    }

    private fun layer(bounds: BoundingBox, range: ZoomRange) = PackageLayer(
        LayerId("base"), "Map", null, PackageAsset("map_data.mbtiles", 0), bounds, range,
    )
}
