/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.tiles.MirTileFrames
import bes.max.bmaps.core.mapengine.tiles.TileSession
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.bytestring.ByteString
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MirLayerParityTest {
    @Test
    fun clippedOverviewFitsSevenLayersAndKeepsMissingCellsTransparent() = runTest {
        val pyramid = TilePyramid(ZoomRange(2, 2), columns = 3, tileSize = 512)
        val layers = List(7) { index ->
            layer("layer$index", (index + 1) / 8f) { key ->
                if (index == 0 && key.column == 1L) null else index + 1
            }
        }
        withFrames(pyramid, layers) { frames ->
            val view = camera(pyramid, 0.0, 1.0)
            val draws = frames.loadRefined(flowOf(view)).first { !it.pending }.frame.draws
            assertEquals(14, draws.size)
            assertEquals(21 * 256 * 256 * 4, draws.sumOf { it.image.rgba.size })
            draws.chunked(2).forEachIndexed { index, (wide, edge) ->
                assertEquals(layers[index].opacity, wide.opacity)
                assertEquals(wide.opacity, edge.opacity)
                assertEquals(index + 1, wide.image.rgba.first().toInt())
                assertEquals(index + 1, edge.image.rgba.first().toInt())
                assertEquals(512, wide.image.width)
                assertEquals(256, edge.image.width)
                assertEquals(256, edge.image.height)
                assertEquals(wide.xy[4], edge.xy[0])
                assertEquals(1536f, edge.xy[4])
            }
            assertEquals(0, draws.first().image.rgba.last().toInt())
            assertEquals(2, draws[2].image.rgba.last().toInt())
        }
    }

    @Test
    fun reversingZoomWhileDetailLoadsRestoresBothLayersWithoutReapplyingOpacity() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 1), tileSize = 16)
        val layers = listOf(
            layer("base", 0.6f) { if (it.level == 0) 10 else 11 },
            layer("relief", 0.4f) { if (it.level == 0) 20 else awaitCancellation() },
        )
        val start = camera(pyramid, 0.0, 1.0).copy(fitScale = 0.5)
        val detail = start.copy(viewport = MapViewport(MapPoint(0.25, 0.25), 2.0),
            visibleWindow = MapWindow(0.0, 0.0, 0.5, 0.5))
        val cameras = MutableStateFlow(start)
        withFrames(pyramid, layers) { frames ->
            var original = emptyList<MirGraphicsQuad>()
            val restored = frames.loadRefined(cameras).first { update ->
                when {
                    update.camera == start && !update.pending && original.isEmpty() -> {
                        original = update.frame.draws
                        assertEquals(2, original.size)
                        cameras.value = detail
                    }
                    update.camera == detail && update.frame.draws.isNotEmpty() -> {
                        assertTrue(update.pending)
                        assertEquals(11, update.frame.draws.single().image.rgba.first().toInt())
                        cameras.value = start
                    }
                    update.camera == start && !update.pending -> return@first true
                }
                false
            }.frame.draws
            assertEquals(listOf(0.6f, 0.4f), restored.map { it.opacity })
            original.indices.forEach { assertSame(original[it].image, restored[it].image) }
        }
    }

    @Test
    fun delayedReliefKeepsCachedStackAlignedAndMissingBaseDoesNotHideLabels() = runTest {
        val pyramid = TilePyramid(ZoomRange(1, 1), columns = 2, tileSize = 16)
        val ready = CompletableDeferred<Unit>()
        val layers = listOf(
            layer("relief", 0.37f) {
                if (it.column == 1L) ready.await()
                30
            },
            layer("base", 0.82f) { if (it.column == 0L) 20 else null },
            layer("hidden", 1f, visible = false) { 40 },
            layer("zero", 0f) { 50 },
            layer("labels", 0.13f) { 10 },
        )
        withFrames(pyramid, layers) { frames ->
            val original = frames.load(flowOf(camera(pyramid, 0.0, 0.5))).first { !it.pending }.frame.draws
            val shifted = camera(pyramid, 0.25, 0.75)
            val settled = frames.loadRefined(flowOf(shifted)).first { update ->
                if (update.pending && update.frame.draws.size == 4) {
                    val draws = update.frame.draws
                    original.indices.forEach { assertSame(original[it].image, draws[it].image) }
                    assertEquals(-8f, draws.first().xy[0])
                    assertEquals(8f, draws.last().xy[0])
                    ready.complete(Unit)
                }
                !update.pending
            }.frame.draws
            assertTrue(ready.isCompleted)
            assertEquals(listOf(30, 30, 20, 10, 10), settled.map { it.image.rgba.first().toInt() })
            assertEquals(listOf(0.37f, 0.37f, 0.82f, 0.13f, 0.13f), settled.map { it.opacity })
            assertContentEquals(settled[1].xy, settled.last().xy)
            assertContentEquals(settled.first().xy, settled[2].xy)
        }
    }

    private fun camera(pyramid: TilePyramid, left: Double, right: Double): MapCameraSnapshot {
        val width = (pyramid.columns * pyramid.tileSize * (right - left)).toInt()
        return MapCameraSnapshot(1, pyramid, MapViewport(MapPoint((left + right) / 2, 0.5), 1 / (right - left)),
            MapWindow(left, 0.0, right, 1.0), IntSize(width, pyramid.tileSize), right - left, 2.0)
    }

    private fun layer(id: String, opacity: Float, visible: Boolean = true, tag: suspend (TileKey) -> Int?) =
        TileLayer(id, TileSourceFactory {
            object : TileSource {
                override suspend fun read(key: TileKey): TileReadResult {
                    val value = tag(key) ?: return TileReadResult.Missing
                    val bytes = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, value.toByte())
                    return TileReadResult.Available(ByteString(bytes), RasterTileFormat.PNG)
                }
                override suspend fun close() = Unit
            }
        }, opacity, visible)

    private suspend fun withFrames(pyramid: TilePyramid, layers: List<TileLayer>, check: suspend (MirTileFrames) -> Unit) {
        val session = TileSession.open(pyramid, layers, {}) { _, _ -> true }
        try {
            val size = pyramid.tileSize
            check(MirTileFrames(session, layers) { bytes ->
                MirPixels(size, size, ByteArray(size * size * 4) { bytes.last() })
            })
        } finally {
            session.close()
        }
    }
}
