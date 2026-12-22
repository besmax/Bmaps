/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.tiles.MirTileFrames
import bes.max.bmaps.core.mapengine.tiles.TileSession
import bes.max.bmaps.core.mapengine.tiles.TileTrial
import bes.max.bmaps.core.mapengine.tiles.TileTrialControls
import bes.max.bmaps.core.mapengine.tiles.VectorDetailSource
import bes.max.bmaps.core.mapengine.vector.DenseStyle
import bes.max.bmaps.core.mapengine.vector.VectorOptions
import bes.max.bmaps.core.mapengine.vector.OfflineVectorStyle
import bes.max.bmaps.core.mapengine.vector.denseStyle
import bes.max.bmaps.core.mapengine.vector.denseVectorImage
import bes.max.bmaps.core.mapengine.vector.offlinePixels
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.io.bytestring.ByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OfflineVectorFrameTest {
    @Test fun defaultPreparationHandlesDenseCompletionAndReleasesPool() = runBlocking {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
        val controls = TileTrialControls()
        val source = object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult {
                assertEquals(TileTrial.Adaptive, controls.applied.value)
                return TileReadResult.Vector(ByteString(road), dense = true)
            }
            override suspend fun close() = Unit
        }
        val layers = listOf(TileLayer("dense", TileSourceFactory { source }))
        val pyramid = TilePyramid(ZoomRange(13, 13), 100, 200, 2, 2, 512)
        val camera = mirCamera(1, 1, MapConfig(pyramid), IntSize(1024, 1024), MapViewport())
        val session = TileSession.open(pyramid, layers, {})
        try {
            val frames = MirTileFrames(session, layers, { error("raster decoder called") }, trials = controls)
            val ready = frames.load(flowOf(camera)).first { !it.pending }
            assertTrue(ready.frame.draws.isNotEmpty())
            assertEquals(TileTrial.Standard, controls.applied.value)
            assertEquals(2, controls.painters.value)
        } finally { session.close() }
        val next = TileSession.open(pyramid, layers, {})
        try {
            assertTrue(next.selectTrial(TileTrial.Cpu4Outer4, 4))
        } finally {
            next.selectTrial(TileTrial.Standard, 2)
            next.close()
        }
    }

    @Test fun overviewOmitsUnconsumedPreviewsAndNames() {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
        for (step in listOf(-1, 0, 3, 128)) assertEquals(null, denseVectorImage(road, overviewStep = step))
        val small = requireNotNull(denseVectorImage(road, overviewStep = 16))
        assertEquals(32, small.image.width)
        assertEquals(32 * 32 * 4, small.image.rgba.size)
        assertEquals(null, small.image.preview)
        assertTrue(small.names.isEmpty())
        assertEquals(null, small.image.indexed)
    }

    @Test fun canvasOverviewLeavesFilteringToPageAssemblyWithoutPreviewOrInspection() {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
        val result = requireNotNull(denseVectorImage(road, native = false, inspect = true, overviewStep = 16))
        assertEquals(512, result.image.width)
        assertTrue(result.image.preview == null)
        assertTrue(result.inspection == null)
    }

    @Test fun overviewCopiesReducedTilesIntoTheirOwnPageQuadrants() = runBlocking {
        fun road(row: Int) = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,
            (row * 2).toByte(),10,32,0)
        val tiles = List(4) { road(2 + 3 * it) }
        val source = object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult {
                val index = (key.row % 2 * 2 + key.column % 2).toInt()
                return TileReadResult.Vector(ByteString(tiles[index]), dense = true)
            }
            override suspend fun close() = Unit
        }
        val layers = listOf(TileLayer("dense", TileSourceFactory { source }))
        val pyramid = TilePyramid(ZoomRange(13, 13), 100, 200, 4, 4, 512)
        val camera = mirCamera(1, 1, MapConfig(pyramid), IntSize(1024, 1024), MapViewport())
        val session = TileSession.open(pyramid, layers, {})
        try {
            val frames = MirTileFrames(session, layers) { error("raster decoder called") }
            val page = frames.loadRefined(flowOf(camera)).first { !it.pending }.frame.draws.first().image
            assertEquals(512, page.width)
            val colors = tiles.map { requireNotNull(denseVectorImage(it, style = denseStyle(13), overviewStep = 2)).image.rgba }
            assertTrue(!colors[0].contentEquals(colors[1]))
            for ((index, rgba) in colors.withIndex()) for (y in 0 until 256) {
                val offset = ((index / 2 * 256 + y) * 512 + index % 2 * 256) * 4
                kotlin.test.assertContentEquals(rgba.copyOfRange(y * 1024, (y + 1) * 1024),
                    page.rgba.copyOfRange(offset, offset + 1024))
            }
        } finally { session.close() }
    }

    @Test fun denseOverdrawKeepsTheTopPaintInOverviews() {
        fun layer(name: String, count: Int): ByteArray {
            val polygon = byteArrayOf(18, 15, 24, 3, 34, 11, 9, 0, 0, 26, 32, 0, 0, 32, 31, 0, 15)
            val length = 6 + name.length + count * polygon.size
            val header = if (length < 128) byteArrayOf(26, length.toByte())
                else byteArrayOf(26, (length or 128).toByte(), (length shr 7).toByte())
            return header + byteArrayOf(120, 2, 10, name.length.toByte()) +
                name.encodeToByteArray() + byteArrayOf(40, 16) + ByteArray(count * polygon.size) { polygon[it % polygon.size] }
        }
        val tile = layer("land", 25) + layer("water", 1)
        val mesh = requireNotNull(OfflineVectorStyle.mesh(tile))
        assertEquals(52, mesh.size)
        val overview = requireNotNull(mesh.offlinePixels())
        for (index in listOf(0, 256 * 512 + 256, 512 * 512 - 1)) {
            assertEquals(listOf(152, 204, 228), (0..2).map { overview.rgba[index * 4 + it].toInt() and 255 })
        }
    }

    @Test fun nightRoadCasingsStayDarkerThanTheirCenters() {
        for (level in listOf(5, 10, 14, 17)) {
            val road = denseStyle(level, night = true).paints.filter { it.layer == "road" }
            assertTrue((road.first().argb and 255) < (road.last().argb and 255))
        }
    }

    @Test fun nightRoundTripReusesSourceAndSeparatesDecodedTileCache() = runBlocking {
        var reads = 0
        val source = VectorDetailSource(object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult {
                reads++
                return TileReadResult.Vector(ByteString(byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)), dense = true)
            }
            override suspend fun close() = Unit
        }, 0)
        val layers = listOf(TileLayer("dense", TileSourceFactory { source }))
        val pyramid = TilePyramid(ZoomRange(0, 0), tileSize = 512)
        val camera = mirCamera(1, 1, MapConfig(pyramid), IntSize(512,512), MapViewport())
        val session = TileSession.open(pyramid, layers, {})
        try {
            val frames = MirTileFrames(session, layers) { error("raster decoder called") }
            suspend fun color(night: Boolean): Int {
                val result = frames.loadRefined(flowOf(camera), VectorOptions(night = night)).first { !it.pending }
                assertEquals(camera.viewport, result.camera.viewport)
                return result.frame.draws.single().image.rgba.first().toInt() and 255
            }
            assertEquals(245, color(false))
            assertTrue(color(true) < 70)
            assertEquals(245, color(false))
            assertEquals(1, reads)
        } finally { session.close() }
    }

    @Test fun denseWorldUsesSixteenSharpTilesWithinPreviewUploadLimit() = runBlocking {
        val road = ByteString(byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0))
        val source = VectorDetailSource(object : TileSource {
            override suspend fun read(key: TileKey) = TileReadResult.Vector(road, dense = true)
            override suspend fun close() = Unit
        }, 2)
        val layers = listOf(TileLayer("dense", TileSourceFactory { source }))
        val pyramid = TilePyramid(ZoomRange(0, 5), tileSize = 512)
        val camera = mirCamera(1, 1, MapConfig(pyramid), IntSize(2048, 2048), MapViewport())
        val session = TileSession.open(pyramid, layers, {})
        try {
            val frames = MirTileFrames(session, layers) { error("raster decoder called") }
            val draws = frames.loadRefined(flowOf(camera)).first { !it.pending }.frame.draws
            assertEquals(16, draws.size)
            assertTrue(draws.all { it.image.width == 512 && it.image.preview?.width == 256 })
            assertTrue(draws.sumOf { requireNotNull(it.image.preview).rgba.size } <= 6 * 1024 * 1024)
            val economical = frames.loadRefined(flowOf(camera), VectorOptions(economy = true)).first { !it.pending }
            assertEquals(4, economical.frame.draws.size)
            assertEquals(camera.viewport, economical.camera.viewport)
            val restored = frames.loadRefined(flowOf(camera)).first { !it.pending }
            assertEquals(16, restored.frame.draws.size)
        } finally { session.close() }
    }

    @Test fun zoomStylePreservesCasingsAndDelaysBuildingsAndStreetNames() {
        val city = denseStyle(10)
        val district = denseStyle(14)
        val street = denseStyle(17)
        assertTrue(city.paints.none { it.layer == "building" })
        assertTrue(district.paints.any { it.layer == "building" })
        assertTrue(!city.lineNames && street.lineNames)
        fun widths(style: DenseStyle) = style.paints.filter { it.layer == "transportation" }.map { requireNotNull(it.width) }
        assertTrue(widths(city).first() < widths(district).first())
        assertTrue(widths(street).first() > widths(district).first())
        assertTrue(widths(street).first() > widths(street).last())
    }

    @Test fun nativeAndCanvasAgreeOnAxisAlignedStrokeAndPreview() {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
        val native = requireNotNull(denseVectorImage(road, native = true)).image
        val canvas = requireNotNull(denseVectorImage(road, native = false)).image
        for (y in listOf(0, 254, 255, 256, 257, 511)) for (channel in 0..3) {
            val i = (512*y+256)*4+channel
            assertTrue(kotlin.math.abs((native.rgba[i].toInt() and 255) - (canvas.rgba[i].toInt() and 255)) <= 2)
        }
        assertEquals(canvas.preview?.rgba?.size, native.preview?.rgba?.size)
    }

    @Test fun childReprojectsTheOriginalPathAndExcludesTheOtherHalf() {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,8,10,32,0)
        fun sample(y: Int): List<Int> {
            val tile = requireNotNull(denseVectorImage(road, VectorDetail(2, 1, y)))
            val index = (256 * 512 + 256) * 4
            return (0..2).map { tile.image.rgba[index + it].toInt() and 255 }
        }
        assertEquals(listOf(255, 248, 230), sample(0))
        assertEquals(listOf(245, 243, 234), sample(1))
    }

    @Test fun indexedAndInspectedTilesKeepExactFallbackAndFeatureGeometry() {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
        val cpu = requireNotNull(denseVectorImage(road))
        val mixed = requireNotNull(denseVectorImage(road, indexed = true, inspect = true))
        assertTrue(cpu.image.rgba.contentEquals(mixed.image.rgba))
        assertTrue(mixed.image.indexed != null)
        assertTrue(cpu.image.indexed == null)
        val inspected = requireNotNull(mixed.inspection)
        assertTrue(inspected.source.features.any { it.layer == "road" })
    }

    @Test fun denseOnlineRoadHasAnOpaqueBaseAndOrderedStroke() {
        val road = byteArrayOf(26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0)
        val tile = requireNotNull(denseVectorImage(road))
        assertTrue(tile.image.opaque)
        assertEquals(512, tile.image.width)
        val index = (256 * 512 + 256) * 4
        assertEquals(listOf(255, 248, 230), (0..2).map { tile.image.rgba[index + it].toInt() and 255 })
        assertEquals(null, denseVectorImage(road.copyOf(road.size - 1)))
    }

    @Test fun overviewUsesTheSameRoadPaintOnAnOpaqueBase() {
        val mesh = requireNotNull(OfflineVectorStyle.mesh(byteArrayOf(
            26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0,
        )))
        val overview = requireNotNull(mesh.offlinePixels())
        assertTrue(overview.opaque)
        assertEquals(512, overview.width)
        val index = (256 * 512 + 256) * 4
        assertEquals(listOf(255,248,230), (0..2).map { overview.rgba[index+it].toInt() and 255 })
    }

    @Test fun rawRoadUsesGpuGeometryAndTileCache() = runBlocking {
        var reads = 0
        val source = object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult {
                reads++
                return TileReadResult.Vector(ByteString(byteArrayOf(
                    26,22,120,2,10,4,114,111,97,100,40,16,18,10,24,2,34,6,9,0,16,10,32,0,
                )))
            }
            override suspend fun close() = Unit
        }
        val layers = listOf(TileLayer("v", TileSourceFactory { source }))
        val pyramid = TilePyramid(ZoomRange(0,0), tileSize = 512)
        val camera = mirCamera(1, 1, MapConfig(pyramid), IntSize(512,512), MapViewport())
        val events = mutableListOf<MapEvent>()
        val session = TileSession.open(pyramid, layers, events::add)
        try {
            val frames = MirTileFrames(session, layers) { error("raster decoder called") }
            repeat(2) {
                val frame = frames.loadRefined(flowOf(camera)).first { !it.pending }.frame
                assertEquals(5, frame.draws.size)
                assertTrue(frame.draws.drop(1).all { it.xy[4] == it.xy[6] && it.xy[5] == it.xy[7] })
                assertTrue(frame.draws.drop(1).all { it.xy[1] in 254f..258f })
            }
            assertEquals(1, reads)
            assertTrue(events.single() is MapEvent.TileLoaded)
        } finally { session.close() }
    }
}
