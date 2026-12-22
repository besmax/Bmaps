/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.render.rotateRaster
import bes.max.bmaps.core.mapengine.metrics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.tiles.DeviceLoad
import bes.max.bmaps.core.mapengine.tiles.MirTileFrame
import bes.max.bmaps.core.mapengine.tiles.MirTileFrames
import bes.max.bmaps.core.mapengine.tiles.TileSession
import bes.max.bmaps.core.mapengine.tiles.TileTrial
import bes.max.bmaps.core.mapengine.tiles.TileTrialControls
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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.bytestring.ByteString
import kotlin.coroutines.ContinuationInterceptor
import kotlin.math.pow
import kotlin.math.abs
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
    ) = TileLayer(id, TileSourceFactory {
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
        layers: List<TileLayer>,
        availableLevels: Set<Int>? = null,
        decode: (ByteArray) -> MirPixels? = { bytes ->
            if (bytes.last() < 0) null else MirPixels(pyramid.tileSize, pyramid.tileSize,
                ByteArray(pyramid.tileSize * pyramid.tileSize * 4).apply { this[0] = bytes.last() })
        },
        timeSource: TimeSource = TimeSource.Monotonic,
        capture: MapPresentationCapture? = null,
        block: suspend (MirTileFrames, List<MapEvent>) -> Unit,
    ) {
        val events = mutableListOf<MapEvent>()
        val session = TileSession.open(pyramid, layers, events::add, capture = { capture }) { _, expected -> expected == pyramid.tileSize }
        try {
            val frames = MirTileFrames(session, layers, decode, availableLevels, timeSource)
            block(frames, events)
        } finally {
            session.close()
        }
    }

    @Test
    fun hotDeviceLimitsStartupBeforeAnyRead() = runTest {
        val pyramid = TilePyramid(ZoomRange(3, 3), 0, 0, 8, 1, 16)
        val trials = TileTrialControls().apply { probe = { DeviceLoad(hot = true) } }
        val started = Channel<Unit>(Channel.UNLIMITED)
        val layers = listOf(layer("image") { started.send(Unit); awaitCancellation() })
        val session = TileSession.open(pyramid, layers, {})
        val frames = MirTileFrames(session, layers, { null }, trials = trials)
        val job = launch { frames.load(MutableStateFlow(camera(pyramid, IntSize(128, 16)))).collect() }
        try {
            started.receive()
            runCurrent()
            assertEquals(1, trials.requests.value)
            assertTrue(started.tryReceive().isFailure)
            assertEquals(1, trials.painters.value)
        } finally {
            job.cancelAndJoin()
            session.close()
        }
    }

    @Test
    fun changingOuterLimitFillsVisibleDemandWithoutCameraInputAndReleasesOnCancellation() = runTest {
        val pyramid = TilePyramid(ZoomRange(3, 3), 0, 0, 8, 1, 16)
        val trials = TileTrialControls().apply { requested.value = TileTrial.Standard }
        val started = Channel<Unit>(Channel.UNLIMITED)
        val layers = listOf(layer("image") { started.send(Unit); awaitCancellation() })
        val session = TileSession.open(pyramid, layers, {})
        val frames = MirTileFrames(session, layers, { null }, trials = trials)
        val job = launch { frames.load(MutableStateFlow(camera(pyramid, IntSize(128, 16)))).collect() }
        try {
            repeat(4) { started.receive() }
            runCurrent()
            assertTrue(started.tryReceive().isFailure)
            trials.requested.value = TileTrial.Cpu4Outer8
            repeat(4) { started.receive() }
            assertEquals(TileTrial.Cpu4Outer8, trials.applied.value)
        } finally {
            job.cancelAndJoin()
            session.close()
        }
        assertEquals(TileTrial.Standard, trials.applied.value)
    }

    @Test
    fun profilingSeparatesWaitingPagesFromSourceReadsAndCacheReuse() = runTest {
        val pyramid = TilePyramid(ZoomRange(3, 3), 0, 0, 5, 1, 16)
        val capture = MapPresentationCapture(null)
        val camera = camera(pyramid, IntSize(80, 16))
        withFrames(pyramid, listOf(layer("image")), capture = capture) { frames, _ ->
            frames.load(camera)
            val first = capture.snapshot().tiles
            assertEquals(5L, first.dispatched)
            assertEquals(5L, first.sourceReads)
            assertEquals(5L, first.prepared)
            assertEquals(0L, first.cacheHits)
            frames.load(camera)
            val second = capture.snapshot().tiles
            assertEquals(5L, second.cacheHits)
            assertEquals(first.sourceReads, second.sourceReads)
            assertEquals(first.dispatched, second.dispatched)
        }
    }

    @Test
    fun returningTileWaitsForItsCancelledReadToDrainWhileNeighborsProgress() = runTest {
        val pyramid = TilePyramid(ZoomRange(3, 3), 0, 0, 8, 1, 16)
        val draining = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val started = Channel<Long>(Channel.UNLIMITED)
        val neighbors = CompletableDeferred<Unit>()
        val source = layer("base") { key ->
            if (key.column == 2L && !draining.isCompleted) {
                started.send(2)
                try {
                    awaitCancellation()
                } finally {
                    draining.complete(Unit)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { release.await() }
                }
            }
            started.send(key.column)
            if (key.column != 7L) neighbors.await()
            available(key.column.toInt())
        }
        fun view(left: Int, right: Int) = camera(pyramid, IntSize(16 * (right - left), 16),
            MapWindow(left / 8.0, 0.0, right / 8.0, 1.0))
        val cameras = MutableStateFlow(view(2, 3))
        val observed = Channel<MirTileFrame>(Channel.UNLIMITED)
        withFrames(pyramid, listOf(source)) { frames, _ ->
            val load = launch { frames.load(cameras).collect { observed.send(it) } }
            try {
                assertEquals(2L, started.receive())
                cameras.value = view(7, 8)
                draining.await()
                assertEquals(7L, started.receive())
                observed.nextFrame { it.camera == cameras.value && !it.pending }
                cameras.value = view(0, 5)
                val first = List(3) { started.receive() }
                assertTrue(2L !in first, "overlapping reads for the returning address")
                release.complete(Unit)
                neighbors.complete(Unit)
                val settled = observed.nextFrame { it.camera == cameras.value && !it.pending }
                assertEquals(listOf(0, 1, 2, 3, 4), settled.frame.draws.map { it.image.rgba.first().toInt() })
            } finally {
                release.complete(Unit)
                neighbors.complete(Unit)
                load.cancelAndJoin()
            }
        }
    }

    @Test
    fun queuedReadsFollowTheLeadingHalfWithoutRestartingVisibleWork() = runTest {
        val pyramid = TilePyramid(ZoomRange(4, 4), 0, 0, 16, 1, 16)
        val started = Channel<Long>(Channel.UNLIMITED)
        fun view(left: Int) = camera(pyramid, IntSize(128, 16),
            MapWindow(left / 16.0, 0.0, (left + 8) / 16.0, 1.0))
        for (direction in listOf(1, -1)) {
            val release = List(16) { CompletableDeferred<Unit>() }
            val source = layer("base") { key ->
                started.send(key.column)
                release[key.column.toInt()].await()
                available(key.column.toInt())
            }
            val cameras = MutableStateFlow(view(4))
            val observed = Channel<MirTileFrame>(Channel.UNLIMITED)
            withFrames(pyramid, listOf(source)) { frames, _ ->
                val load = launch { frames.load(cameras).collect { observed.send(it) } }
                try {
                    assertEquals(setOf(6L, 7L, 8L, 9L), List(4) { started.receive() }.toSet())
                    cameras.value = view(4 + direction)
                    observed.nextFrame { it.camera == cameras.value }
                    release[if (direction == 1) 7 else 8].complete(Unit)
                    assertEquals(if (direction == 1) 10L else 5L, started.receive())
                } finally {
                    load.cancelAndJoin()
                }
            }
        }
    }

    @Test
    fun failedSourceTileLeavesNeighborsVisibleAndRecoversOnRetry() = runTest {
        val pyramid = TilePyramid(ZoomRange(13, 13), 100, 200, 7, 8, 256)
        val clock = kotlin.time.TestTimeSource()
        var failed = true
        val offline = layer("offline") { key ->
            if (failed && key == TileKey(13, 100, 200)) TileReadResult.Failed(TileReadFailure.IO) else available()
        }
        withFrames(pyramid, listOf(offline), decode = {
            MirPixels(256, 256, ByteArray(256 * 256 * 4) { -1 })
        }, timeSource = clock) { frames, events ->
            val start = camera(pyramid, IntSize(700, 800))
            val first = frames.load(start).draws.first { it.xy[0] == 0f && it.xy[1] == 0f }.image
            assertFalse(first.opaque)
            assertEquals(-1, first.rgba.last().toInt())
            failed = false
            clock += kotlin.time.Duration.parse("1s")
            assertTrue(frames.load(start).draws.all { it.image.opaque })
            assertEquals(57, events.size)
        }
    }

    @Test
    fun overviewStartsNearCameraButPreservesDrawOrder() = runTest {
        val pyramid = TilePyramid(ZoomRange(13, 13), 4771, 2366, 33, 34, 512)
        val image = MirPixels(512, 512, ByteArray(512 * 512 * 4))
        withFrames(pyramid, listOf(layer("offline")), decode = { image }) { frames, events ->
            val draws = frames.load(camera(pyramid, IntSize(1056, 1088))).draws
            assertTrue(draws.size <= 48)
            assertTrue(draws.all { it.image.width <= 192 && it.image.height <= 192 })
            assertEquals(33 * 34 * 32 * 32 * 4, draws.sumOf { it.image.rgba.size })
            val key = events.filterIsInstance<MapEvent.TileLoaded>().first().key
            assertTrue(key.column - 4771 in 8L..23L && key.row - 2366 in 8L..23L)
            assertEquals(0f, draws.first().xy[0])
            assertEquals(0f, draws.first().xy[1])
        }
    }

    @Test
    fun largeOfflineMapFitsAtOpeningAndAfterZoomOut() = runTest {
        val pyramid = TilePyramid(ZoomRange(13, 17), 4771, 2366, 33, 34, 512)
        val image = MirPixels(512, 512, ByteArray(512 * 512 * 4) { -1 })
        withFrames(pyramid, listOf(layer("offline")), decode = { image }) { frames, events ->
            val start = camera(pyramid, IntSize(1056, 1088))
            val draws = frames.load(start).draws
            assertEquals(33 * 34, events.filterIsInstance<MapEvent.TileLoaded>().size)
            assertTrue(draws.size in 1..48 && draws.sumOf { it.image.rgba.size } <= 6 * 1024 * 1024)
            assertTrue(draws.all { it.image.opaque })
            assertEquals(1056.0 * 1088, draws.sumOf { ((it.xy[4] - it.xy[0]) * (it.xy[5] - it.xy[1])).toDouble() })
            frames.load(camera(pyramid, IntSize(1056, 1088), MapWindow(.45, .45, .55, .55)))
            assertTrue(frames.load(start).draws.isNotEmpty())
        }
    }

    @Test
    fun offlineOverviewCoversOddEdgesWhenEvenTheLowestLevelExceedsTheFrameBudget() = runTest {
        val pyramid = TilePyramid(ZoomRange(13, 17), 100, 200, 9, 7, 256)
        withFrames(pyramid, listOf(layer("offline")), decode = {
            MirPixels(256, 256, ByteArray(256 * 256 * 4) { -1 })
        }) { frames, events ->
            val start = camera(pyramid, IntSize(900, 700))
            val draws = frames.load(start).draws
            assertEquals(63, events.filterIsInstance<MapEvent.TileLoaded>().count { it.key.level == 13 })
            assertTrue(draws.size <= 48 && draws.sumOf { it.image.rgba.size } <= 6 * 1024 * 1024)
            assertEquals(900f, draws.maxOf { it.xy[4] })
            assertEquals(700f, draws.maxOf { it.xy[5] })
            assertEquals(630000f, draws.sumOf { ((it.xy[4] - it.xy[0]) * (it.xy[5] - it.xy[1])).toDouble() }.toFloat())
            assertTrue(draws.all { it.image.opaque })
            frames.load(start)
            assertEquals(63, events.size)
            val close = frames.load(camera(pyramid, IntSize(900, 700), MapWindow(0.0, 0.0, .25, .25)))
            assertTrue(close.draws.isNotEmpty() && close.draws.all { it.image.width == 256 })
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
        val capture = MapPresentationCapture(null)
        withFrames(pyramid, layers, timeSource = testScheduler.timeSource, capture = capture) { frames, _ ->
            val load = launch { frames.load(cameras).collect { observed.send(it) } }
            try {
                attempts.receive()
                observed.nextFrame { !it.pending }
                for ((index, backoffMs) in listOf(250L, 500L, 1_000L).withIndex()) {
                    val offset = (index + 1) / 100.0
                    val moved = camera(pyramid, layout, MapWindow(offset, 0.0, 1.0 + offset, 1.0))
                    cameras.value = moved
                    assertTrue(observed.nextFrame { it.camera == moved }.pending)
                    assertEquals(index.toLong(), capture.snapshot().tiles.retries)
                    advanceTimeBy(backoffMs - 1)
                    runCurrent()
                    assertTrue(attempts.tryReceive().isFailure)
                    advanceTimeBy(1)
                    attempts.receive()
                    assertEquals(index + 1L, capture.snapshot().tiles.retries)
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

    @Test
    fun portraitSimulatorRefinesPixelsBetweenIntegerLevelsWithoutMagnifyingTheParent() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 3))
        val view = mirCamera(1, 0, MapConfig(pyramid), IntSize(1206, 2622), MapViewport())
        withFrames(pyramid, listOf(layer("base"))) { frames, events ->
            val last = frames.loadRefined(flowOf(view)).filter { !it.pending }.toList().last()
            assertEquals(16, last.frame.draws.size)
            assertTrue(last.frame.draws.all { it.image.width == 512 && it.image.preview?.width == 256 })
            assertEquals(64, events.filterIsInstance<MapEvent.TileLoaded>().count { it.key.level == 3 })
        }
    }

    @Test
    fun refinedFlowPublishesTheCoarseFrameThenOneCompleteAtlasFrameAtTheByteLimit() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 3))
        val view = camera(pyramid, IntSize(1920, 3000), MapWindow(0.0, -0.28125, 1.0, 1.28125))
        val base = layer("base", opacity = 0.7f) { available((it.row * 8 + it.column).toInt()) }
        withFrames(pyramid, listOf(base), decode = { bytes ->
            val size = pyramid.tileSize
            MirPixels(size, size, ByteArray(size * size * 4) { (bytes.last() + it / (4 * size) + it % 4).toByte() })
        }) { frames, events ->
            val complete = frames.loadRefined(flowOf(view)).filter { !it.pending }.toList()
            assertEquals(2, complete.size)
            val coarse = complete.first().frame.draws
            val fine = complete.last().frame.draws
            assertEquals(16, coarse.size)
            assertEquals(16, fine.size)
            assertEquals(16 * 1024 * 1024, fine.sumOf { it.image.rgba.size })
            assertEquals(4 * 1024 * 1024, coarse.sumOf { it.image.rgba.size })
            fine.forEachIndexed { index, draw ->
                assertSame(coarse[index].image, draw.image.preview)
                assertContentEquals(coarse[index].xy, draw.xy)
                assertEquals(0.7f, draw.opacity)
                assertEquals(512, draw.image.width)
                assertEquals(512, draw.image.height)
                for (y in listOf(0, 255, 256, 511)) for (x in listOf(0, 255, 256, 511)) {
                    val childTag = (index / 4 * 2 + y / 256) * 8 + index % 4 * 2 + x / 256
                    for (channel in 0..3) {
                        assertEquals((childTag + y % 256 + channel).toByte(), draw.image.rgba[(y * 512 + x) * 4 + channel])
                    }
                }
            }
            assertEquals(64, events.filterIsInstance<MapEvent.TileLoaded>().count { it.key.level == 3 })
        }
    }

    @Test
    fun clippedParentsAndParentsWithMissingChildrenKeepTheirCoarseImages() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 3), tileSize = 32)
        val view = camera(pyramid, IntSize(240, 256), MapWindow(0.0625, 0.0, 1.0, 1.0))
        val base = layer("base") { if (it == TileKey(3, 7, 7)) TileReadResult.Missing else available() }
        withFrames(pyramid, listOf(base)) { frames, events ->
            val complete = frames.loadRefined(flowOf(view)).filter { !it.pending }.toList()
            assertEquals(2, complete.size)
            val coarse = complete.first().frame.draws
            val fine = complete.last().frame.draws
            assertEquals(16, fine.size)
            for (index in fine.indices) {
                if (index % 4 == 0 || index == 15) assertSame(coarse[index].image, fine[index].image)
                else assertSame(coarse[index].image, fine[index].image.preview)
            }
            assertFalse(events.filterIsInstance<MapEvent.TileLoaded>().any { it.key.level == 3 && it.key.column < 2 })
        }
    }

    @Test
    fun refinementSkipsLayerStacksSparseGapsAndOversizedAssemblies() = runTest {
        suspend fun check(pyramid: TilePyramid, layers: List<TileLayer>, levels: Set<Int>? = null) {
            val side = 1 shl (pyramid.levels.max - pyramid.levels.min)
            val view = camera(pyramid, IntSize(pyramid.columns * side * pyramid.tileSize, pyramid.rows * side * pyramid.tileSize))
            withFrames(pyramid, layers, levels) { frames, events ->
                val complete = frames.loadRefined(flowOf(view)).filter { !it.pending }.toList()
                assertEquals(1, complete.size)
                assertFalse(events.filterIsInstance<MapEvent.TileLoaded>().any { it.key.level == pyramid.levels.max })
            }
        }
        check(TilePyramid(ZoomRange(0, 3), tileSize = 32), listOf(layer("a"), layer("b")))
        check(TilePyramid(ZoomRange(0, 3), tileSize = 32), listOf(layer("a")), setOf(1, 3))
        check(TilePyramid(ZoomRange(3, 5), columns = 5, rows = 1), listOf(layer("a")))
    }

    @Test
    fun movementDebouncesRefinementAndCancelsOutstandingChildReads() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 3), tileSize = 32)
        val view = camera(pyramid, IntSize(256, 256))
        val cameras = MutableStateFlow(view)
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val base = layer("base") {
            if (it.level == 3) {
                started.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            available()
        }
        withFrames(pyramid, listOf(base)) { frames, _ ->
            val observed = Channel<MirTileFrame>(Channel.UNLIMITED)
            val load = launch { frames.loadRefined(cameras).collect { observed.send(it) } }
            try {
                observed.nextFrame { !it.pending }
                repeat(3) { step ->
                    advanceTimeBy(80)
                    val moved = view.copy(visibleWindow = MapWindow(0.001 * (step + 1), 0.0, 1.0, 1.0))
                    cameras.value = moved
                    observed.nextFrame { it.camera == moved && !it.pending }
                    assertFalse(started.isCompleted)
                }
                advanceTimeBy(120)
                started.await()
                val outside = view.copy(visibleWindow = MapWindow(1.0, 0.0, 2.0, 1.0))
                cameras.value = outside
                assertTrue(observed.nextFrame { it.camera == outside }.frame.draws.isEmpty())
                cancelled.await()
            } finally {
                load.cancelAndJoin()
            }
        }
    }

    @Test
    fun overlappingPansAndReversalReuseRefinedPagesAndReadOnlyNewChildren() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 4))
        withFrames(pyramid, listOf(layer("base"))) { frames, events ->
            val first = frames.refinedWindow(pyramid, 0, 0)
            val moved = frames.loadRefined(flowOf(refinementCamera(pyramid, 2, 0))).filter { !it.pending }.toList()
            val overlap = listOf(0 to 2, 1 to 3, 4 to 6, 5 to 7)
            for ((next, old) in overlap) {
                assertSame(first[old].image, moved.first().frame.draws[next].image)
                assertSame(first[old].image, moved.last().frame.draws[next].image)
            }
            assertEquals(48, events.filterIsInstance<MapEvent.TileLoaded>().count { it.key.level == 4 })
            val reversed = frames.refinedWindow(pyramid, 0, 0)
            first.indices.forEach { assertSame(first[it].image, reversed[it].image) }
            assertEquals(48, events.filterIsInstance<MapEvent.TileLoaded>().count { it.key.level == 4 })
        }
    }

    @Test
    fun refinedCacheEvictsTheLeastRecentlyUsedWindowUnderBytePressure() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 4))
        withFrames(pyramid, listOf(layer("base"))) { frames, events ->
            val first = frames.refinedWindow(pyramid, 0, 0)
            frames.refinedWindow(pyramid, 0, 2)
            frames.refinedWindow(pyramid, 0, 0)
            frames.refinedWindow(pyramid, 0, 4)
            val retained = frames.refinedWindow(pyramid, 0, 0)
            first.indices.forEach { assertSame(first[it].image, retained[it].image) }
            assertEquals(96, events.filterIsInstance<MapEvent.TileLoaded>().count { it.key.level == 4 })
            frames.refinedWindow(pyramid, 0, 2)
            assertEquals(128, events.filterIsInstance<MapEvent.TileLoaded>().count { it.key.level == 4 })
        }
    }

    @Test
    fun singlePageLargerThanTheRasterUploadBudgetNeverReadsChildren() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 1), tileSize = 1024)
        withFrames(pyramid, listOf(layer("base"))) { frames, events ->
            val view = camera(pyramid, IntSize(2048, 2048))
            val complete = frames.loadRefined(flowOf(view)).filter { !it.pending }.toList().single()
            assertEquals(1024, complete.frame.draws.single().image.width)
            assertEquals(listOf(TileKey(0, 0, 0)), events.filterIsInstance<MapEvent.TileLoaded>().map { it.key })
        }
    }

    @Test
    fun zoomJitterKeepsTheLevelUntilScaleMovesPastTheTransition() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 4), tileSize = 32)
        val steps = listOf(1.49 to 1, 1.51 to 1, 1.48 to 1, 1.8 to 2, 1.49 to 2, 1.2 to 1)
        val snapshots = steps.map { (zoom, level) ->
            mirCamera(1, 0, MapConfig(pyramid), IntSize(32, 32), MapViewport(scale = 2.0.pow(zoom))) to level
        }
        assertSourceLevels(pyramid, snapshots)
    }

    @Test
    fun panningAcrossTheByteLimitDemotesImmediatelyAndWaitsForHeadroomBeforePromoting() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 3))
        fun view(left: Double, right: Double) =
            camera(pyramid, IntSize(1536, 1024), MapWindow(left, 0.0, right, 0.5))
        val exact = view(0.0, 0.75)
        val over = view(0.001, 0.751)
        assertSourceLevels(pyramid, listOf(exact to 3, over to 2, exact to 2, over to 2, view(0.0, 0.5) to 3))
    }

    private suspend fun assertSourceLevels(pyramid: TilePyramid, snapshots: List<Pair<MapCameraSnapshot, Int>>) =
        kotlinx.coroutines.coroutineScope {
            val cameras = MutableStateFlow(snapshots.first().first)
            val observed = Channel<MirTileFrame>(Channel.UNLIMITED)
            withFrames(pyramid, listOf(layer("level") { available(it.level) })) { frames, _ ->
                val collector = launch { frames.load(cameras).collect { observed.send(it) } }
                try {
                    for ((view, level) in snapshots) {
                        cameras.value = view
                        val draws = observed.nextFrame { it.camera == view && !it.pending }.frame.draws
                        assertEquals(setOf(level), draws.map { it.image.rgba.first().toInt() }.toSet())
                        assertTrue(draws.size <= 48 && draws.sumOf { it.image.rgba.size } <= 6 * 1024 * 1024)
                    }
                } finally {
                    collector.cancelAndJoin()
                }
            }
        }

    @Test
    fun partiallyClippedCachedPagesStaySharpWhileNewEdgeTilesStayCoarse() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 4))
        withFrames(pyramid, listOf(layer("base"))) { frames, events ->
            val original = frames.refinedWindow(pyramid, 0, 0)
            val shifted = camera(pyramid, IntSize(2048, 1024), MapWindow(0.001, 0.0, 0.501, 0.25))
            val draws = frames.loadRefined(flowOf(shifted)).filter { !it.pending }.toList().last().frame.draws
            assertEquals(10, draws.size)
            for (row in 0..1) {
                for (column in 0..3) assertSame(original[row * 4 + column].image, draws[row * 5 + column].image)
                assertEquals(null, draws[row * 5 + 4].image.preview)
            }
            assertEquals(32, events.filterIsInstance<MapEvent.TileLoaded>().count { it.key.level == 4 })
        }
    }

    @Test
    fun fullyVisibleReplacementsDisplaceClippedHitsAtThePageLimit() = runTest {
        val pyramid = TilePyramid(ZoomRange(0, 4))
        val size = IntSize(2048, 2048)
        withFrames(pyramid, listOf(layer("base"))) { frames, events ->
            val initial = camera(pyramid, size, MapWindow(0.0, 0.0, 0.5, 0.5))
            val before = frames.loadRefined(flowOf(initial)).toList().last().frame.draws
            assertEquals(16, before.count { it.image.preview != null })

            val shifted = camera(pyramid, size, MapWindow(0.0625, 0.0, 0.625, 0.5))
            val after = frames.loadRefined(flowOf(shifted)).toList().last().frame.draws
            assertEquals(20, after.size)
            for (row in 0 until 4) {
                assertEquals(null, after[row * 5].image.preview)
                for (column in 1..3) assertSame(before[row * 4 + column].image, after[row * 5 + column].image)
                assertTrue(after[row * 5 + 4].image.preview != null)
            }
            assertEquals(80, events.filterIsInstance<MapEvent.TileLoaded>().count { it.key.level == 4 })
        }
    }

    private fun refinementCamera(pyramid: TilePyramid, column: Int, row: Int) =
        camera(pyramid, IntSize(2048, 1024), MapWindow(column / 8.0, row / 8.0, (column + 4) / 8.0, (row + 2) / 8.0))

    private suspend fun MirTileFrames.refinedWindow(pyramid: TilePyramid, column: Int, row: Int): List<MirGraphicsQuad> =
        loadRefined(flowOf(refinementCamera(pyramid, column, row))).first { frame ->
            !frame.pending && frame.frame.draws.size == 8 && frame.frame.draws.all { it.image.preview != null }
        }.frame.draws

    private suspend fun Channel<MirTileFrame>.nextFrame(matches: (MirTileFrame) -> Boolean): MirTileFrame {
        while (true) {
            val candidate = receive()
            if (matches(candidate)) return candidate
        }
    }

    private suspend fun MirTileFrames.load(camera: MapCameraSnapshot): MirGraphicsFrame =
        load(flowOf(camera)).first { !it.pending }.frame

    @Test
    fun quarterTurnLoadsTheNewlyExposedRowsWithoutStretchingPixels() = runTest {
        val pyramid = TilePyramid(ZoomRange(2, 2), columns = 4, rows = 4)
        val snapshot = camera(pyramid, IntSize(1024, 512), MapWindow(0.0, .25, 1.0, .75))
        val rotated = snapshot.copy(viewport = snapshot.viewport.copy(rotation = 90.0))
        withFrames(pyramid, listOf(layer("offline"))) { frames, events ->
            val raster = frames.load(rotated).rotateRaster(rotated)
            val keys = events.filterIsInstance<MapEvent.TileLoaded>().map { it.key }.toSet()
            assertTrue(TileKey(2, 1, 0) in keys && TileKey(2, 2, 3) in keys)
            assertTrue(raster.draws.any { abs(it.xy[0] - 1024f) < .001f && abs(it.xy[1]) < .001f })
        }
    }
}
