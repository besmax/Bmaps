/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.tiles.WorldTileCoverage
import bes.max.bmaps.core.mapengine.tiles.localViewport
import bes.max.bmaps.core.mapengine.tiles.worldTileCoverage
import bes.max.bmaps.core.mapengine.tiles.worldViewport
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorldTileWindowTest {
    @Test fun invalidLegacySizesHaveNoWindow() {
        for (size in listOf(0, 4097)) assertNull(worldTileWindow(ZoomRange(0, 2), size, MapViewport()))
    }

    @Test
    fun logicalCoveragePreservesFullMirLevelsAboveIntSizedWorlds() {
        val levels = ZoomRange(31, 52)
        val coverage = assertNotNull(worldTileCoverage(levels, 512))
        val lastAtMin = (1L shl 31) - 1
        val lastAtMax = (1L shl 52) - 1

        assertEquals(levels, coverage.levels)
        assertEquals(512, coverage.tileSize)
        assertEquals(TileKey(31, lastAtMin, 0), coverage.sourceKey(31, row = 0, column = lastAtMin))
        assertEquals(TileKey(52, lastAtMax, lastAtMax - 1),
            coverage.sourceKey(52, row = lastAtMax - 1, column = lastAtMax))
        assertNull(coverage.sourceKey(30, row = 0, column = 0))
        assertNull(coverage.sourceKey(53, row = 0, column = 0))
        assertNull(coverage.sourceKey(52, row = lastAtMax + 1, column = 0))
        assertNull(coverage.sourceKey(52, row = 0, column = lastAtMax + 1))
        assertNull(worldTileWindow(levels, 512, MapViewport()))
    }

    @Test
    fun logicalCoverageChecksLongAddressesAtTheIntegerLimit() {
        val coverage = assertNotNull(worldTileCoverage(ZoomRange(0, 63), 256))
        val lastAt62 = (1L shl 62) - 1

        assertEquals(TileKey(0, 0, 0), coverage.sourceKey(0, row = 0, column = 0))
        assertEquals(TileKey(63, Long.MAX_VALUE, Long.MAX_VALUE - 1),
            coverage.sourceKey(63, row = Long.MAX_VALUE - 1, column = Long.MAX_VALUE))
        assertNull(coverage.sourceKey(62, row = lastAt62 + 1, column = 0))
        assertNull(coverage.sourceKey(63, row = Long.MIN_VALUE, column = 0))
        assertNull(coverage.sourceKey(63, row = 0, column = -1))
        assertNull(coverage.sourceKey(64, row = 0, column = 0))
    }

    @Test
    fun logicalCoverageRejectsInvalidConfiguration() {
        assertNull(worldTileCoverage(ZoomRange(-1, 23), 256))
        assertNull(worldTileCoverage(ZoomRange(23, 22), 256))
        assertNull(worldTileCoverage(ZoomRange(0, 64), 256))
        assertNull(worldTileCoverage(ZoomRange(0, 23), 0))
        assertNull(worldTileCoverage(ZoomRange(0, 23), 4097))
    }

    @Test
    fun highestSourceLevelUsesRegionalWindowWithoutMovingViewport() {
        val levels = ZoomRange(0, 23)
        val world = MapViewport(MapPoint(0.6123, 0.3123), 65536.0)
        val global = TilePyramid(ZoomRange(0, 22))
        assertEquals(global, worldTileWindow(levels, 256, world.copy(scale = 32_767.0)))
        val region = assertNotNull(worldTileWindow(levels, 256, world.copy(scale = 32_768.0)))
        assertEquals(TilePyramid(ZoomRange(8, 23), 154, 77, 4, 4), region)
        assertEquals(23, region.levels.max)
        assertEquals(region, worldTileWindow(levels, 256, world))
        assertNotNull(region.engineSize())
        val restored = region.worldViewport(region.localViewport(world))
        assertEquals(world.center.x, restored.center.x, 1e-12)
        assertEquals(world.center.y, restored.center.y, 1e-12)
        assertEquals(world.scale, restored.scale)
        assertEquals(region, worldTileWindow(levels, 256, world.copy(scale = 24_000.0), region))
        assertEquals(region, worldTileWindow(levels, 256, world.copy(scale = 16_384.0), region))
        assertEquals(global, worldTileWindow(levels, 256, world.copy(scale = 16_383.0), region))
        assertEquals(0, worldTileWindow(levels, 256, world.copy(scale = 1_000.0), region)?.levels?.min)
    }

    @Test
    fun movingBeyondRegionalCenterRebasesAtWorldEdges() {
        val levels = ZoomRange(0, 23)
        val regionalLevels = ZoomRange(8, 23)
        val initial = MapViewport(MapPoint(0.5, 0.5), 65_536.0)
        val first = assertNotNull(worldTileWindow(levels, 256, initial))
        val boundary = initial.copy(center = MapPoint(129.0 / 256, 127.0 / 256))
        assertEquals(first, worldTileWindow(levels, 256, boundary, first))

        val rebases = listOf(
            MapPoint(0.8, 0.2) to TilePyramid(regionalLevels, 202, 49, 4, 4),
            MapPoint(0.0, 0.0) to TilePyramid(regionalLevels, 0, 0, 4, 4),
            MapPoint(1.0, 1.0) to TilePyramid(regionalLevels, 252, 252, 4, 4),
        )
        for ((point, expected) in rebases) {
            val moved = initial.copy(center = point)
            val next = assertNotNull(worldTileWindow(levels, 256, moved, first))
            assertEquals(expected, next)
            assertNotEquals(first, next)
            assertTrue(next.localViewport(moved).center.isValid)
            assertNotNull(next.engineSize())
            assertEquals(moved, next.worldViewport(next.localViewport(moved)))
        }
    }
}

// Preserve the historical fitting oracle for coverage regression tests.
private fun worldTileWindow(levels: ZoomRange, tileSize: Int, world: MapViewport, previous: TilePyramid? = null): TilePyramid? {
    if (levels.min !in 0..30 || levels.max !in levels.min..30 || !world.center.isValid) return null
    return worldTileCoverage(levels, tileSize)?.fitLegacyWindow(world, previous)
}

private fun WorldTileCoverage.fitLegacyWindow(world: MapViewport, previous: TilePyramid?): TilePyramid? {
    val global = TilePyramid(levels, columns = 1 shl levels.min, rows = 1 shl levels.min, tileSize = tileSize)
    if (global.engineSize() != null) return global
    if (levels.min > 8) return null
    val regional = world.scale >= if (previous?.levels?.min == 8) 16_384 else 32_768
    if (!regional) {
        val maxGlobal = (levels.max downTo levels.min).firstOrNull {
            global.copy(levels = ZoomRange(levels.min, it)).engineSize() != null
        } ?: return null
        return global.copy(levels = ZoomRange(levels.min, maxGlobal))
    }
    if (previous?.levels?.min == 8) {
        val local = previous.localViewport(world).center
        if (local.x in 0.25..0.75 && local.y in 0.25..0.75) return previous
    }
    return TilePyramid(ZoomRange(8, levels.max),
        originColumn = (floor(world.center.x * 256).toLong() - 2).coerceIn(0, 252),
        originRow = (floor(world.center.y * 256).toLong() - 2).coerceIn(0, 252),
        columns = 4, rows = 4, tileSize = tileSize).takeIf { it.engineSize() != null }
}
