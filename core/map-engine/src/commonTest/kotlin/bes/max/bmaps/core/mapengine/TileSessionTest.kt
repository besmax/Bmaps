/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.integration.MapRenderer

import bes.max.bmaps.core.mapengine.metrics.TileMetrics
import bes.max.bmaps.core.mapengine.tiles.TilePayload
import bes.max.bmaps.core.mapengine.tiles.TileSession
import bes.max.bmaps.core.mapengine.tiles.TileTrial
import bes.max.bmaps.core.mapengine.tiles.VectorDetailSource
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.runTest
import kotlinx.io.buffered
import kotlinx.io.bytestring.ByteString
import kotlinx.io.readByteArray

class TileSessionTest {
    @Test fun secondRasterSessionCannotMultiplyTheActivePreparationLimit() = runTest {
        val owner = TileSession.open(pyramid, emptyList(), {})
        val other = TileSession.open(pyramid, emptyList(), {})
        val release = CompletableDeferred<Unit>()
        try {
            assertTrue(owner.selectTrial(TileTrial.Adaptive, 1))
            assertTrue(other.selectTrial(TileTrial.Adaptive, 2))
            assertFalse(other.selectTrial(TileTrial.Cpu4Outer8, 4))
            val first = launch(start = CoroutineStart.UNDISPATCHED) { owner.prepare { release.await() } }
            val waiting = async(start = CoroutineStart.UNDISPATCHED) { other.prepare { 42 } }
            assertFalse(waiting.isCompleted)
            release.complete(Unit)
            first.join()
            assertEquals(42, waiting.await())
        } finally {
            release.complete(Unit)
            owner.selectTrial(TileTrial.Standard, 2)
            owner.close()
            other.close()
        }
    }

    @Test fun adaptivePreparationSharesOneLimitAcrossRasterAndVectorWork() = runTest {
        val session = TileSession.open(pyramid, emptyList(), {})
        val release = CompletableDeferred<Unit>()
        try {
            assertTrue(session.selectTrial(TileTrial.Adaptive, 1))
            val painting = CompletableDeferred<Unit>()
            val first = launch {
                session.vectorWork(dense = true) {
                    painting.complete(Unit)
                    release.await()
                }
            }
            painting.await()
            val entered = CompletableDeferred<Unit>()
            val second = launch(start = CoroutineStart.UNDISPATCHED) {
                session.prepare { entered.complete(Unit) }
            }
            assertFalse(entered.isCompleted)
            assertTrue(session.selectTrial(TileTrial.Adaptive, 2))
            entered.await()
            assertFalse(first.isCompleted)
            second.join()
            release.complete(Unit)
            first.join()
        } finally {
            release.complete(Unit)
            session.selectTrial(TileTrial.Standard, 2)
            session.close()
        }
    }

    @Test fun sharingCapacityCannotBypassTheDenseWorkerLimit() = runTest {
        val ordinary = TileSession.open(pyramid, emptyList(), {})
        val trial = TileSession.open(pyramid, emptyList(), {}, budget = bes.max.mir.tiles.TileWorkBudget(8, 8))
        try {
            val dispatcher = ordinary.vectorWork(dense = true) { coroutineContext[kotlin.coroutines.ContinuationInterceptor] }
            val active = kotlinx.coroutines.flow.MutableStateFlow(0)
            val work = List(8) {
                async {
                    trial.vectorWork(dense = true) {
                        val count = active.updateAndGet { it + 1 }
                        try {
                            assertTrue(count <= 2)
                            assertSame(dispatcher, coroutineContext[kotlin.coroutines.ContinuationInterceptor])
                        } finally {
                            active.updateAndGet { it - 1 }
                        }
                    }
                }
            }
            work.awaitAll()
        } finally {
            ordinary.close()
            trial.close()
        }
    }

    @Test fun closingSessionWithdrawsQueuedSourceFromSharedAdmission() = runTest {
        val budget = bes.max.mir.tiles.TileWorkBudget(1, 1)
        var calls = 0
        val source = object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult {
                calls++
                return TileReadResult.Missing
            }
            override suspend fun close() = Unit
        }
        val session = TileSession.open(pyramid, listOf(TileLayer("a", TileSourceFactory { source })), {},
            budget = budget)
        val holder = launch(start = CoroutineStart.UNDISPATCHED) { budget.client().read { awaitCancellation() } }
        try {
            val read = launch(start = CoroutineStart.UNDISPATCHED) { session.readBytes("a", 0, 0, 0) }
            yield()
            assertEquals(0, calls)
            session.close()
            assertTrue(read.isCancelled)
        } finally {
            holder.cancelAndJoin()
            session.close()
        }
        assertEquals(0, calls)
    }

    @Test fun tileCaptureCountsOutcomesAndFreezesOnStop() = runTest {
        val renderer = MapRenderer()
        val capture = renderer.startPresentationProfiling()
        val block = CompletableDeferred<Unit>()
        var call = 0
        val source = object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult = when (++call) {
                1 -> TileReadResult.Available(ByteString(bytes), RasterTileFormat.PNG)
                2 -> TileReadResult.Missing
                3 -> error("source failure")
                else -> { block.complete(Unit); awaitCancellation() }
            }
            override suspend fun close() = Unit
        }
        val session = TileSession.open(pyramid, listOf(TileLayer("a", TileSourceFactory { source })), {},
            validate = { _, _ -> true }, capture = { renderer.presentationCapture.value })
        try {
            repeat(3) { session.readBytes("a", 0, 0, 0) }
            val work = launch { session.readBytes("a", 0, 0, 0) }
            block.await()
            work.cancelAndJoin()
            val profile = assertNotNull(renderer.stopPresentationProfiling(capture)).tiles
            assertEquals(4L, profile.sourceReads)
            assertEquals(1L, profile.available)
            assertEquals(1L, profile.missing)
            assertEquals(1L, profile.failed)
            assertEquals(1L, profile.cancelled)
            assertEquals(0, profile.activeReads)
            assertEquals(1, profile.peakReads)
            assertTrue(profile.sourceNanos >= 0L)
            capture.tileMetrics.readStarted()
            assertEquals(profile, capture.snapshot().tiles)
            assertEquals(0L, renderer.startPresentationProfiling().snapshot().tiles.sourceReads)
        } finally {
            session.close()
        }
    }

    @Test fun concurrentTileWorkRetainsAllSamplesAndSeparatesQueueTime() = runTest {
        val metrics = TileMetrics()
        val jobs = List(24) {
            launch(Dispatchers.Default) {
                metrics.readStarted()
                yield()
                metrics.readFinished(17)
                metrics.dispatched(31, retry = true)
                metrics.prepared(23)
            }
        }
        jobs.joinAll()
        val result = metrics.snapshot()
        assertEquals(24L, result.sourceReads)
        assertEquals(0, result.activeReads)
        assertEquals(24 * 17L, result.sourceNanos)
        assertEquals(24 * 31L, result.queueNanos)
        assertEquals(24L, result.retries)
        assertEquals(24 * 23L, result.preparationNanos)
    }

    @Test fun vectorDetailSharesTheRealParentAcrossFourChildren() = runTest {
        val calls = mutableListOf<TileKey>()
        val source = VectorDetailSource(object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult {
                calls.add(key)
                yield()
                return TileReadResult.Vector(ByteString(bytes), dense = true)
            }
            override suspend fun close() = Unit
        }, 14)
        val requests = List(4) { i ->
            async { source.read(TileKey(15, 20L + i % 2, 40L + i / 2)) }
        }.awaitAll()
        assertEquals(listOf(TileKey(14, 10, 20)), calls)
        requests.forEachIndexed { index, result ->
            assertEquals(VectorDetail(2, index % 2, index / 2), assertIs<TileReadResult.Vector>(result).detail)
        }
        assertIs<TileReadResult.Failed>(source.read(TileKey(18, 0, 0)))
        source.close()
        assertEquals(TileReadResult.Failed(TileReadFailure.CLOSED), source.read(TileKey(15, 20, 40)))
    }

    private val pyramid = TilePyramid(ZoomRange(0, 1))
    private val bytes = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    @Test fun independentStreamsMissingAndCorruptResults() = runTest {
        val events = mutableListOf<MapEvent>()
        var mode = 0
        val source = object : TileSource {
            override suspend fun read(key: TileKey) = when (mode) {
                0 -> TileReadResult.Available(ByteString(bytes), RasterTileFormat.PNG)
                1 -> TileReadResult.Missing
                else -> TileReadResult.Available(ByteString(byteArrayOf(1)), RasterTileFormat.PNG)
            }
            override suspend fun close() {}
        }
        val session = TileSession.open(pyramid, listOf(TileLayer("a", TileSourceFactory { source })), events::add) { _, _ -> true }
        val first = session.stream("a", 0, 0, 0)!!.buffered()
        val second = session.stream("a", 0, 0, 0)!!.buffered()
        first.use { assertContentEquals(bytes, it.readByteArray()) }
        second.use { assertContentEquals(bytes, it.readByteArray()) }
        assertEquals(2, events.filterIsInstance<MapEvent.TileLoaded>().size)
        events.clear()
        mode = 1; assertNull(session.stream("a", 0, 0, 0)); assertIs<MapEvent.TileMissing>(events.single())
        events.clear()
        mode = 2; assertNull(session.stream("a", 0, 0, 0)); assertIs<MapEvent.TileFailed>(events.single())
        session.close()
        assertNull(session.stream("a", 0, 0, 0))
    }
    @Test fun shutdownCancelsReadsAndClosesAllSourcesExactlyOnce() = runTest {
        val started = CompletableDeferred<Unit>()
        var closed = 0
        val source = object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult { started.complete(Unit); awaitCancellation() }
            override suspend fun close() { closed++ }
        }
        val session = TileSession.open(pyramid, listOf(TileLayer("a", TileSourceFactory { source })), {}) { _, _ -> true }
        val read = async { session.stream("a", 0, 0, 0) }
        started.await(); session.close(); session.close()
        assertTrue(read.isCancelled); assertEquals(1, closed)
    }
    @Test fun partialOpenFailureReleasesPreviouslyOpenedSources() = runTest {
        var closed = false
        val source = object : TileSource {
            override suspend fun read(key: TileKey) = TileReadResult.Missing
            override suspend fun close() { closed = true }
        }
        assertFailsWith<IllegalStateException> {
            TileSession.open(pyramid, listOf(TileLayer("a", TileSourceFactory { source }), TileLayer("b", TileSourceFactory { error("fixture") })), {})
        }
        assertTrue(closed)
    }

    @Test fun bytesTranslatesLongLocalAddressesAndIgnoresInvalidOrClosedRequests() = runTest {
        val keys = mutableListOf<TileKey>()
        val events = mutableListOf<MapEvent>()
        val extent = TilePyramid(ZoomRange(2, 63), originColumn = 3, originRow = 1)
        val session = openSession(extent, events) { key ->
            keys += key
            TileReadResult.Available(ByteString(bytes), RasterTileFormat.PNG)
        }
        val side = 1L shl 61
        val row = side - 2
        val column = side - 1
        val key = TileKey(63, Long.MAX_VALUE, 2 * side - 2)
        assertContentEquals(bytes, session.bytes("a", row, column, 61))
        assertNull(session.bytes("a", side, column, 61))
        assertNull(session.bytes("a", row, side, 61))
        assertNull(session.bytes("a", -1, 0, 0))
        assertNull(session.bytes("a", 0, 0, 62))
        session.close()
        assertNull(session.bytes("a", row, column, 61))
        assertEquals(listOf(key), keys)
        assertEquals(listOf<MapEvent>(MapEvent.TileLoaded("a", key)), events)
    }

    @Test fun bytesValidatesSizeFormatAndDimensionsAndReportsReadOutcomes() = runTest {
        val events = mutableListOf<MapEvent>()
        val key = TileKey(0, 0, 0)
        val jpeg = byteArrayOf(-1, -40, -1)
        fun available(payload: ByteArray, format: RasterTileFormat = RasterTileFormat.PNG) =
            TileReadResult.Available(ByteString(payload), format)
        var result: TileReadResult? = available(bytes)
        var dimensionsMatch = true
        val session = openSession(pyramid, events, validate = { _, size -> dimensionsMatch && size == pyramid.tileSize }) {
            result ?: error("source read failed")
        }
        suspend fun expectRejected(response: TileReadResult?, event: MapEvent) {
            result = response
            events.clear()
            assertNull(session.bytes("a", 0, 0, 0))
            assertEquals(event, events.single())
        }
        val corrupt = MapEvent.TileFailed("a", key, TileReadFailure.CORRUPT_DATA)
        expectRejected(available(bytes.copyOf(2_000_001)), corrupt)
        expectRejected(available(jpeg), corrupt)
        expectRejected(available(bytes, RasterTileFormat.JPEG), corrupt)
        dimensionsMatch = false
        expectRejected(available(bytes), corrupt)
        dimensionsMatch = true
        expectRejected(TileReadResult.Missing, MapEvent.TileMissing("a", key))
        expectRejected(TileReadResult.Failed(TileReadFailure.NETWORK), MapEvent.TileFailed("a", key, TileReadFailure.NETWORK))
        expectRejected(null, MapEvent.TileFailed("a", key, TileReadFailure.IO))
        events.clear()
        result = available(jpeg, RasterTileFormat.JPEG)
        assertContentEquals(jpeg, session.bytes("a", 0, 0, 0))
        assertEquals(MapEvent.TileLoaded("a", key), events.single())
        session.close()
    }

    @Test fun typedByteReadDistinguishesAbsenceFromFailures() = runTest {
        val events = mutableListOf<MapEvent>()
        val key = TileKey(0, 0, 0)
        var response: TileReadResult = TileReadResult.Missing
        val session = openSession(pyramid, events) { response }
        try {
            assertEquals(TilePayload.Missing, session.readBytes("a", 0, 0, 0))
            response = TileReadResult.Failed(TileReadFailure.NETWORK)
            assertEquals(TilePayload.Failed(TileReadFailure.NETWORK), session.readBytes("a", 0, 0, 0))
            response = TileReadResult.Available(ByteString(byteArrayOf(1)), RasterTileFormat.PNG)
            assertEquals(TilePayload.Failed(TileReadFailure.CORRUPT_DATA), session.readBytes("a", 0, 0, 0))
            response = TileReadResult.Available(ByteString(bytes), RasterTileFormat.PNG)
            assertContentEquals(bytes, assertIs<TilePayload.Available>(session.readBytes("a", 0, 0, 0)).bytes)
            assertEquals(listOf(MapEvent.TileMissing("a", key), MapEvent.TileFailed("a", key, TileReadFailure.NETWORK),
                MapEvent.TileFailed("a", key, TileReadFailure.CORRUPT_DATA), MapEvent.TileLoaded("a", key)), events)
        } finally {
            session.close()
        }
    }

    @Test fun closeDrainsConcurrentByteReadsAndDiscardsLateOutcomes() = runTest {
        val events = mutableListOf<MapEvent>()
        val cancelled = List(2) { CompletableDeferred<Unit>() }
        val release = List(2) { CompletableDeferred<Unit>() }
        var closes = 0
        val session = openSession(pyramid, events, onClose = { closes++ }) { key ->
            val index = key.column.toInt()
            try {
                awaitCancellation()
            } catch (_: CancellationException) {
                cancelled[index].complete(Unit)
                withContext(NonCancellable) { release[index].await() }
                if (index == 0) TileReadResult.Missing else TileReadResult.Failed(TileReadFailure.CLOSED)
            }
        }
        val reads = List(2) { column ->
            async(start = CoroutineStart.UNDISPATCHED) { session.bytes("a", 0, column.toLong(), 1) }
        }
        val closing = async { session.close() }
        try {
            cancelled.forEach { it.await() }
            assertNull(session.bytes("a", 0, 0, 0))
            release[0].complete(Unit)
            reads[0].join()
            assertEquals(0, closes)
            assertFalse(closing.isCompleted)
        } finally {
            release.forEach { it.complete(Unit) }
        }
        closing.await()
        assertTrue(reads.all { it.isCancelled })
        assertTrue(events.isEmpty())
        session.close()
        assertEquals(1, closes)
    }

    @Test fun closingOneGenerationLeavesTheNextGenerationReadActive() = runTest {
        val oldEvents = mutableListOf<MapEvent>()
        val newEvents = mutableListOf<MapEvent>()
        val old = openSession(pyramid, oldEvents) { awaitCancellation() }
        val release = CompletableDeferred<Unit>()
        val next = openSession(pyramid, newEvents) {
            release.await()
            TileReadResult.Available(ByteString(bytes), RasterTileFormat.PNG)
        }
        val oldRead = async(start = CoroutineStart.UNDISPATCHED) { old.bytes("a", 0, 0, 0) }
        val nextRead = async(start = CoroutineStart.UNDISPATCHED) { next.bytes("a", 0, 0, 0) }
        old.close()
        release.complete(Unit)
        assertContentEquals(bytes, nextRead.await())
        assertTrue(oldRead.isCancelled)
        assertNull(old.bytes("a", 0, 0, 0))
        assertTrue(oldEvents.isEmpty())
        assertEquals(MapEvent.TileLoaded("a", TileKey(0, 0, 0)), newEvents.single())
        next.close()
    }

    private suspend fun openSession(
        extent: TilePyramid,
        events: MutableList<MapEvent>,
        validate: (ByteArray, Int) -> Boolean = { _, _ -> true },
        onClose: () -> Unit = {},
        readTile: suspend (TileKey) -> TileReadResult,
    ): TileSession {
        val source = object : TileSource {
            override suspend fun read(key: TileKey) = readTile(key)
            override suspend fun close() = onClose()
        }
        return TileSession.open(extent, listOf(TileLayer("a", TileSourceFactory { source })), events::add, validate = validate)
    }
}
