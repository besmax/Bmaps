/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.bytestring.ByteString
import kotlin.coroutines.ContinuationInterceptor
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.TimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class MirTileFramesTest {
    private val world = MapWindow(0.0, 0.0, 1.0, 1.0)

    private fun available(tag: Int = 0) = TileReadResult.Available(
        ByteString(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, tag.toByte())), RasterTileFormat.PNG
    )

    private fun layer(
        id: String,
        opacity: Float = 1f,
        visible: Boolean = true,
        readTile: suspend (TileKey) -> TileReadResult = { available() },
    ) = RasterLayer(id, TileSourceFactory {
        object : TileSource {
            override suspend fun read(key: TileKey) = readTile(key)
            override suspend fun close() = Unit
        }
    }, opacity, visible)

    private fun camera(pyramid: TilePyramid, layout: IntSize, window: MapWindow = world): MapCameraSnapshot {
        val side = pyramid.tileSize * 2.0.pow(pyramid.levels.max - pyramid.levels.min)
        val fit = minOf(layout.width / (pyramid.columns * side), layout.height / (pyramid.rows * side))
        val scale = layout.width / (pyramid.columns * side * (window.right - window.left)) / fit
        val center = MapPoint((window.left + window.right) / 2, (window.top + window.bottom) / 2)
        return MapCameraSnapshot(1, pyramid, MapViewport(center, scale), window, layout, fit, maxOf(1.0, scale))
    }

    private suspend fun withFrames(
        pyramid: TilePyramid,
        layers: List<RasterLayer>,
        availableLevels: Set<Int>? = null,
        decode: (ByteArray) -> MirPixels? = { bytes ->
            if (bytes.last() < 0) null else MirPixels(pyramid.tileSize, pyramid.tileSize,
                ByteArray(pyramid.tileSize * pyramid.tileSize * 4).apply { this[0] = bytes.last() })
        },
        timeSource: TimeSource = TimeSource.Monotonic,
        block: suspend (MirTileFrames, List<MapEvent>) -> Unit,
    ) {
        val events = mutableListOf<MapEvent>()
        val session = RasterTileSession.open(pyramid, layers, events::add) { _, expected -> expected == pyramid.tileSize }
        try {
            val frames = MirTileFrames(session, layers, decode, availableLevels, timeSource)
            block(frames, events)
        } finally {
            session.close()
        }
    }

    @Test
    fun microPanReusesDecodedLayersAndPositionsThemInTheUnclampedWindow() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 0), tileSize = 32)
        val layers = listOf(layer("base") { available(1) }, layer("hidden", visible = false),
            layer("transparent", opacity = 0f), layer("labels", opacity = 0.4f) { available(2) })
        withFrames(pyramid, layers) { frames, events ->
            val first = frames.load(camera(pyramid, IntSize(128, 64), MapWindow(-0.5, 0.0, 1.5, 1.0)))
            assertEquals(128, first.width)
            assertEquals(64, first.height)
            assertEquals(listOf(1f, 0.4f), first.draws.map { it.opacity })
            assertEquals(listOf(1, 2), first.draws.map { it.image.rgba.first().toInt() })
            val next = frames.load(camera(pyramid, IntSize(128, 64), MapWindow(-0.484375, 0.0, 1.515625, 1.0)))
            assertEquals(2, next.draws.size)
            for (i in first.draws.indices) {
                assertSame(first.draws[i].image, next.draws[i].image)
                assertContentEquals(floatArrayOf(32f, 0f, 96f, 0f, 96f, 64f, 32f, 64f), first.draws[i].xy)
                assertContentEquals(floatArrayOf(31f, 0f, 95f, 0f, 95f, 64f, 31f, 64f), next.draws[i].xy)
            }
            assertEquals(listOf("base", "labels"), events.filterIsInstance<MapEvent.TileLoaded>().map { it.layerId }.sorted())
        }
    }

    @Test
    fun exactTileBoundariesAtLongLocalOffsetsFetchOneRegionalTile() = runTest {
        val pyramid = TilePyramid(ZoomRange(2, 35), originColumn = 2, originRow = 1, tileSize = 32)
        val side = 1L shl 33
        val step = 1.0 / side
        val window = MapWindow(0.75, 0.5, 0.75 + step, 0.5 + step)
        withFrames(pyramid, listOf(layer("a"))) { frames, events ->
            val draw = frames.load(camera(pyramid, IntSize(32, 32), window)).draws.single()
            assertContentEquals(floatArrayOf(0f, 0f, 32f, 0f, 32f, 32f, 0f, 32f), draw.xy)
            assertEquals(listOf(MapEvent.TileLoaded("a", TileKey(35, 2 * side + 3 * side / 4, side + side / 2))), events)
        }
    }

    @Test
    fun countAndByteBudgetsAllowExactFitsAndCoarsenAllVisibleLayersTogether() = runTest {
        suspend fun check(columns: Int, rows: Int, size: Int, layerCount: Int, expectedLevel: Int) {
            val pyramid = TilePyramid(ZoomRange(2, 4), columns = columns, rows = rows, tileSize = size)
            val layers = List(layerCount) { layer("layer$it") }
            withFrames(pyramid, layers) { frames, events ->
                val frame = frames.load(camera(pyramid, IntSize(columns * 4 * size, rows * 4 * size)))
                val edge = 1 shl (expectedLevel - 2)
                val expected = layers.flatMap { layer ->
                    (0 until columns * edge).flatMap { x ->
                        (0 until rows * edge).map { y -> MapEvent.TileLoaded(layer.id, TileKey(expectedLevel, x.toLong(), y.toLong())) }
                    }
                }
                assertEquals(expected.size, frame.draws.size)
                assertEquals(expected.size, events.size)
                assertEquals(expected.toSet(), events.toSet())
            }
        }
        check(3, 1, 128, 1, 4) // 48 tiles.
        check(4, 1, 128, 1, 3) // 64 tiles exceed the count budget.
        check(3, 1, 256, 2, 3) // 24 tiles at level 3 use exactly 6 MiB.
        check(1, 1, 256, 2, 3) // 32 tiles at level 4 exceed only the byte budget.
    }

    @Test
    fun sparseAbsoluteLevelsSkipAGapWhenCoarseningForTheFrameBudget() = runTest {
        val pyramid = TilePyramid(ZoomRange(4, 7), tileSize = 32)
        withFrames(pyramid, listOf(layer("a")), availableLevels = setOf(4, 5, 7)) { frames, events ->
            val frame = frames.load(camera(pyramid, IntSize(256, 256)))
            assertEquals(4, frame.draws.size)
            assertEquals(setOf(TileKey(5, 0, 0), TileKey(5, 1, 0), TileKey(5, 0, 1), TileKey(5, 1, 1)),
                events.filterIsInstance<MapEvent.TileLoaded>().map { it.key }.toSet())
        }
    }

    @Test
    fun emptyCoverageAndUnreadableTilesProduceNoQuads() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 0), tileSize = 16)
        val layers = listOf(layer("missing") { TileReadResult.Missing },
            layer("invalid") { TileReadResult.Available(ByteString(byteArrayOf(0)), RasterTileFormat.PNG) },
            layer("undecodable") { available(-1) })
        withFrames(pyramid, layers) { frames, events ->
            val camera = camera(pyramid, IntSize(16, 16))
            val outside = frames.load(camera.copy(visibleWindow = MapWindow(1.0, 0.0, 2.0, 1.0)))
            assertTrue(outside.draws.isEmpty())
            assertTrue(events.isEmpty())
            assertTrue(frames.load(camera).draws.isEmpty())
            val key = TileKey(0, 0, 0)
            assertEquals(setOf<MapEvent>(MapEvent.TileMissing("missing", key),
                MapEvent.TileFailed("invalid", key, TileReadFailure.CORRUPT_DATA),
                MapEvent.TileLoaded("undecodable", key)), events.toSet())
        }
    }

    @Test
    fun throwingDecoderSkipsOnlyTheFailingTile() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 0), tileSize = 16)
        val decoded = MirPixels(16, 16, ByteArray(16 * 16 * 4))
        val layers = listOf(layer("faulty") { available(1) }, layer("valid") { available(2) })
        withFrames(pyramid, layers, decode = { bytes ->
            if (bytes.last() == 1.toByte()) error("fixture decoder failure")
            decoded
        }) { frames, _ ->
            val frame = frames.load(camera(pyramid, IntSize(16, 16)))
            assertSame(decoded, frame.draws.single().image)
        }
    }

    @Test
    fun concurrentReadsRunOffCallerAndCancellationLeavesNextLoadUsable() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 1), tileSize = 16)
        val started = Channel<ContinuationInterceptor?>(Channel.UNLIMITED)
        val retry = CompletableDeferred<Unit>()
        val layers = listOf(layer("a") {
            if (!retry.isCompleted) {
                started.send(currentCoroutineContext()[ContinuationInterceptor])
                awaitCancellation()
            }
            available()
        })
        val caller = currentCoroutineContext()[ContinuationInterceptor]
        withFrames(pyramid, layers) { frames, events ->
            val camera = camera(pyramid, IntSize(32, 32))
            val old = async { frames.load(camera) }
            try {
                repeat(2) { assertNotEquals(caller, started.receive()) }
            } finally {
                old.cancelAndJoin()
            }
            assertTrue(old.isCancelled)
            assertTrue(events.isEmpty())
            retry.complete(Unit)
            val fresh = frames.load(camera.copy(generation = 1))
            assertEquals(4, fresh.draws.size)
            assertEquals(4, events.filterIsInstance<MapEvent.TileLoaded>().size)
        }
    }

    @Test
    fun keepsVisibleReadsAndPublishesCompletedTilesDuringCameraJitter() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 1), tileSize = 16)
        val started = Channel<Long>(Channel.UNLIMITED)
        val cancelled = Channel<Long>(Channel.UNLIMITED)
        val release = List(2) { CompletableDeferred<Unit>() }
        val layers = listOf(layer("a") { key ->
            started.send(key.column)
            try {
                release[key.column.toInt()].await()
                available(key.column.toInt() + 1)
            } catch (failure: CancellationException) {
                cancelled.trySend(key.column)
                throw failure
            }
        })
        val layout = IntSize(32, 16)
        val initial = camera(pyramid, layout, MapWindow(0.0, 0.0, 1.0, 0.5))
        val cameras = MutableStateFlow(initial)
        val observed = Channel<MirTileFrame>(Channel.UNLIMITED)
        withFrames(pyramid, layers) { frames, _ ->
            val load = launch { frames.load(cameras).collect { observed.send(it) } }
            try {
                assertEquals(setOf(0L, 1L), setOf(started.receive(), started.receive()))
                release[0].complete(Unit)
                val first = observed.nextFrame { it.pending && it.frame.draws.size == 1 }
                val retained = first.frame.draws.single().image
                for (offset in listOf(0.001, -0.002, 0.003)) {
                    val jitter = camera(pyramid, layout, MapWindow(offset, 0.0, 1.0 + offset, 0.5))
                    cameras.value = jitter
                    val updated = observed.nextFrame { it.camera == jitter }
                    assertTrue(updated.pending)
                    assertSame(retained, updated.frame.draws.single().image)
                }

                release[1].complete(Unit)
                val complete = observed.nextFrame { it.camera == cameras.value && !it.pending }
                assertEquals(listOf(1, 2), complete.frame.draws.map { it.image.rgba.first().toInt() })
                assertSame(retained, complete.frame.draws.first().image)
                assertTrue(started.tryReceive().isFailure)
                assertTrue(cancelled.tryReceive().isFailure)
            } finally {
                load.cancelAndJoin()
            }
        }
    }

    @Test
    fun cancelsOnlyTheTileThatLeavesTheLatestPlan() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 1), tileSize = 16)
        val started = Channel<Long>(Channel.UNLIMITED)
        val cancelled = Channel<Long>(Channel.UNLIMITED)
        val finishRight = CompletableDeferred<Unit>()
        val layers = listOf(layer("a") { key ->
            started.send(key.column)
            try {
                if (key.column == 0L) awaitCancellation()
                finishRight.await()
                available(2)
            } catch (failure: CancellationException) {
                cancelled.trySend(key.column)
                throw failure
            }
        })
        val layout = IntSize(32, 16)
        val cameras = MutableStateFlow(camera(pyramid, layout, MapWindow(0.0, 0.0, 1.0, 0.5)))
        val observed = Channel<MirTileFrame>(Channel.UNLIMITED)
        withFrames(pyramid, layers) { frames, _ ->
            val load = launch { frames.load(cameras).collect { observed.send(it) } }
            try {
                assertEquals(setOf(0L, 1L), setOf(started.receive(), started.receive()))
                val right = camera(pyramid, layout, MapWindow(0.5, 0.0, 1.0, 0.5))
                cameras.value = right
                assertEquals(0L, cancelled.receive())
                finishRight.complete(Unit)
                val frame = observed.nextFrame { it.camera == right && !it.pending }.frame
                assertEquals(2, frame.draws.single().image.rgba.first().toInt())
                assertTrue(started.tryReceive().isFailure)
                assertTrue(cancelled.tryReceive().isFailure)
            } finally {
                load.cancelAndJoin()
            }
        }
    }

    @Test
    fun retriesNetworkAndDecodeFailuresOnlyAfterAMoveAndKeepsMissingTilesSuppressed() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 0), tileSize = 16)
        val layout = IntSize(16, 16)
        val cameras = MutableStateFlow(camera(pyramid, layout))
        val observed = Channel<MirTileFrame>(Channel.UNLIMITED)
        var networkReads = 0
        var decodeReads = 0
        val layers = listOf(
            layer("network") {
                if (++networkReads == 1) TileReadResult.Failed(TileReadFailure.NETWORK) else available(1)
            },
            layer("decode") { available(if (++decodeReads == 1) -1 else 2) },
            layer("missing") { TileReadResult.Missing },
        )
        withFrames(pyramid, layers, timeSource = testScheduler.timeSource) { frames, events ->
            val load = launch { frames.load(cameras).collect { observed.send(it) } }
            try {
                assertTrue(observed.nextFrame { !it.pending }.frame.draws.isEmpty())
                advanceTimeBy(5_000)
                runCurrent()
                assertTrue(observed.tryReceive().isFailure)

                val moved = camera(pyramid, layout, MapWindow(0.01, 0.0, 1.01, 1.0))
                cameras.value = moved
                val final = observed.nextFrame { it.camera == moved && !it.pending }
                assertEquals(listOf(1, 2), final.frame.draws.map { it.image.rgba.first().toInt() })
                assertEquals(1, events.count { it is MapEvent.TileMissing && it.layerId == "missing" })
                assertEquals(1, events.count { it is MapEvent.TileFailed && it.layerId == "network" })
                assertEquals(2, events.count { it is MapEvent.TileLoaded && it.layerId == "decode" })
            } finally {
                load.cancelAndJoin()
            }
        }
    }

    @Test
    fun backsOffAndCapsRetriesForAFailedTileThatRemainsVisible() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 0), tileSize = 16)
        val layout = IntSize(16, 16)
        val cameras = MutableStateFlow(camera(pyramid, layout))
        val observed = Channel<MirTileFrame>(Channel.UNLIMITED)
        val attempts = Channel<Unit>(Channel.UNLIMITED)
        val layers = listOf(layer("failing") {
            attempts.send(Unit)
            TileReadResult.Failed(TileReadFailure.TIMEOUT)
        })
        withFrames(pyramid, layers, timeSource = testScheduler.timeSource) { frames, _ ->
            val load = launch { frames.load(cameras).collect { observed.send(it) } }
            try {
                attempts.receive()
                observed.nextFrame { !it.pending }
                for ((index, backoffMs) in listOf(250L, 500L, 1_000L).withIndex()) {
                    val offset = (index + 1) / 100.0
                    val moved = camera(pyramid, layout, MapWindow(offset, 0.0, 1.0 + offset, 1.0))
                    cameras.value = moved
                    assertTrue(observed.nextFrame { it.camera == moved }.pending)
                    advanceTimeBy(backoffMs - 1)
                    runCurrent()
                    assertTrue(attempts.tryReceive().isFailure)
                    advanceTimeBy(1)
                    attempts.receive()
                    observed.nextFrame { it.camera == moved && !it.pending }
                }

                val moved = camera(pyramid, layout, MapWindow(0.04, 0.0, 1.04, 1.0))
                cameras.value = moved
                assertFalse(observed.nextFrame { it.camera == moved }.pending)
                advanceTimeBy(5_000)
                runCurrent()
                assertTrue(attempts.tryReceive().isFailure)

                val outside = camera(pyramid, layout, MapWindow(1.0, 0.0, 2.0, 1.0))
                cameras.value = outside
                observed.nextFrame { it.camera == outside && !it.pending }
                cameras.value = moved
                attempts.receive()
                observed.nextFrame { it.camera == moved && !it.pending }
            } finally {
                load.cancelAndJoin()
            }
        }
    }

    private suspend fun Channel<MirTileFrame>.nextFrame(matches: (MirTileFrame) -> Boolean): MirTileFrame {
        while (true) {
            val candidate = receive()
            if (matches(candidate)) return candidate
        }
    }

    private suspend fun MirTileFrames.load(camera: MapCameraSnapshot): MirGraphicsFrame =
        load(flowOf(camera)).first { !it.pending }.frame
}
