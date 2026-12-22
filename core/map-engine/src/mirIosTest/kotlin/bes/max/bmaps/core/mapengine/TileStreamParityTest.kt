/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.integration.MirTileTransition

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.render.MirZoomBlend
import bes.max.bmaps.core.mapengine.tiles.MirTileFrames
import bes.max.bmaps.core.mapengine.tiles.TileSession
import bes.max.mir.*
import bes.max.mir.graphics.GraphicsFrame
import bes.max.mir.graphics.TextureImage
import bes.max.mir.tiles.*
import bes.max.mir.tiles.TileLayer as StreamLayer
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.io.bytestring.ByteString

class TileStreamParityTest {
    private val trace = listOf(0, 1, 0)
    private fun pixels(column: Int) = TextureImage(32, 32, ByteArray(4096) {
        if (it % 4 == 3) -1 else (column + 1).toByte()
    })
    private fun sample(frame: GraphicsFrame): Pair<Int, Float> {
        val draw = frame.draws.single()
        assertContentEquals(floatArrayOf(0f,0f,32f,0f,32f,32f,0f,32f), draw.xy)
        val full = floatArrayOf(0f,0f,1f,0f,1f,1f,0f,1f)
        assertContentEquals(full, draw.uv ?: full)
        assertEquals(32, draw.image.width)
        assertEquals(32, draw.image.height)
        assertContentEquals(pixels(draw.image.rgba.first().toInt() - 1).rgba, draw.image.rgba)
        return draw.image.rgba.first().toInt() to draw.opacity
    }

    @Test fun replaySettledRasterAndTransparentLayerOnIndependentOwners() = runBlocking {
        for (alpha in listOf(1f, .5f)) {
            val current = adapter(alpha)
            val candidate = stream(alpha)
            assertEquals(trace.map { it + 1 to alpha }, current)
            assertEquals(current, candidate)
        }
    }

    private suspend fun adapter(alpha: Float): List<Pair<Int, Float>> {
        val pyramid = TilePyramid(ZoomRange(1, 1), columns = 2, tileSize = 32)
        val layer = TileLayer("map", TileSourceFactory {
            object : TileSource {
                override suspend fun read(key: TileKey) = TileReadResult.Available(
                    ByteString(byteArrayOf(-119,80,78,71,13,10,26,10,key.column.toByte())), RasterTileFormat.PNG)
                override suspend fun close() = Unit
            }
        }, alpha)
        val session = TileSession.open(pyramid, listOf(layer), {}) { _, _ -> true }
        try {
            val frames = MirTileFrames(session, listOf(layer)) { pixels(it.last().toInt()) }
            val blend = MirZoomBlend()
            val transition = MirTileTransition()
            return trace.map { column ->
                val x = column * .5
                val camera = MapCameraSnapshot(1, pyramid, MapViewport(MapPoint(x + .25, .5), 2.0),
                    MapWindow(x, 0.0, x + .5, 1.0), IntSize(32,32), .5, 2.0)
                frames.load(flowOf(camera)).collect { blend.update(transition.grid(it, camera)) }
                blend.advance(120_000_000L)
                sample(assertNotNull(blend.project(camera)))
            }
        } finally {
            session.close()
        }
    }

    private fun <T> MirResult<T>.ok() = assertIs<MirResult.Ok<T>>(this).value

    private suspend fun stream(alpha: Float) = withTimeout(10_000L) {
        val limits = TileLimits(2, 2, 4, 16384, 100, 48, 6291456, 6291456, 4194304, 16777216, 1048576)
        val layer = StreamLayer(LayerId("map"), "fixture", 1, listOf(TileLevel(1,64,32,32,32,1.0)),
            listOf(SceneBounds(0.0,0.0,64.0,32.0)), TileReader { key, _ ->
                MirResult.Ok(byteArrayOf(key.column.toByte()))
            }, TilePainter { _, input -> MirResult.Ok(pixels(input.first().toInt())) }, 1, TileCost(1,0,4096))
        val stream = openTileStream(this, limits) {}.ok()
        var clock = 0L
        try {
            stream.replace(listOf(layer)).ok()
            stream.compose(listOf(TilePlacement(layer.id, alpha))).ok()
            trace.map { column ->
                stream.update(SceneViewport(Camera(16.0 + column * 32,16.0,1.0,0.0),32,32), 1).ok()
                var value: Pair<Int, Float>? = null
                withTimeout(5000L) {
                    while (value == null) {
                        clock += 150_000_000L
                        val frame = stream.acquire(clock).ok()
                        try {
                            if (!frame.pending && !frame.animating) {
                                assertEquals(0, frame.failed)
                                assertEquals(0, frame.missing)
                                assertFalse(frame.limited)
                                value = sample(frame.graphics)
                            }
                        } finally {
                            stream.finish(frame, TileSubmission.Submitted).ok()
                        }
                        delay(1)
                    }
                }
                checkNotNull(value)
            }
        } finally {
            stream.close().ok()
        }
    }
}
