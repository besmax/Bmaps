/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.mir.decodeVectorFeatures
import bes.max.mir.tiles.TileWorkBudget
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.Buffer
import kotlinx.io.RawSource

internal sealed interface RasterTileBytes {
    class Available(val bytes: ByteArray) : RasterTileBytes
    class Dense(
        val image: MirPixels,
        val names: List<bes.max.mir.VectorName>,
        val inspection: VectorInspection? = null,
    ) : RasterTileBytes
    class Vector(val mesh: bes.max.mir.VectorMesh) : RasterTileBytes
    data object Missing : RasterTileBytes
    data class Failed(val reason: TileReadFailure) : RasterTileBytes
}

internal class RasterTileSession private constructor(
    private val pyramid: TilePyramid,
    private val sources: Map<String, TileSource>,
    private val onEvent: (MapEvent) -> Unit,
    private val preparationClient: TileWorkBudget.Client,
    private val client: TileWorkBudget.Client?,
    private val capture: () -> MapPresentationCapture?,
    private val validate: (ByteArray, Int) -> Boolean,
) {
    val presentation get() = capture()
    val metrics get() = capture()?.tileMetrics
    private val detailSource = sources.values.singleOrNull() as? VectorDetailSource
    val denseGrid = pyramid.tileSize == 512 && detailSource != null
    private val lock = Mutex()
    private val closeLock = Mutex()
    private var closed = false
    private val readers = mutableSetOf<Job>()
    private val inspected = InspectedSources()

    suspend fun <T> prepare(dense: Boolean = false, work: suspend () -> T): T {
        suspend fun admitted() = if (dense || pool.active) preparationClient.prepare(work) else work()
        return if (client == null) admitted() else client.prepare { admitted() }
    }

    private val trialOwner = Any()

    suspend fun selectTrial(trial: TileTrial, painters: Int, idle: Boolean = false) =
        pool.select(trialOwner, trial, painters, idle)

    internal suspend fun <T> vectorWork(dense: Boolean, block: suspend CoroutineScope.() -> T): T {
        val dispatcher = if (dense && !pool.owns(trialOwner)) denseWorkers else Dispatchers.Default
        return withContext(dispatcher) {
            prepare(dense) { block() }
        }
    }

    private suspend fun fetch(layer: String, key: TileKey, probe: TileMetrics?): TileReadResult {
        suspend fun read() = probe.measureRead { sources.getValue(layer).read(key) }
        return if (client == null) read() else client.read { read() }
    }

    suspend fun clearInspection() = inspected.clear()

    suspend fun stream(layer: String, row: Int, column: Int, level: Int): RawSource? =
        bytes(layer, row.toLong(), column.toLong(), level)?.let { payload -> Buffer().apply { write(payload) } }

    suspend fun bytes(layer: String, row: Long, column: Long, level: Int): ByteArray? =
        (readBytes(layer, row, column, level) as? RasterTileBytes.Available)?.bytes

    suspend fun readBytes(layer: String, row: Long, column: Long, level: Int, night: Boolean = false, indexed: Boolean = false, inspect: Boolean = false,
                          overviewStep: Int = 1): RasterTileBytes = coroutineScope {
        val key = pyramid.sourceKey(level, row, column)
            ?: return@coroutineScope RasterTileBytes.Failed(TileReadFailure.INVALID_REQUEST)
        val job = currentCoroutineContext().job
        if (!lock.withLock { !closed && readers.add(job) }) {
            return@coroutineScope RasterTileBytes.Failed(TileReadFailure.CLOSED)
        }
        val probe = metrics
        suspend fun finish(outcome: RasterTileBytes) = complete(layer, key, outcome).also { probe?.completed(it) }
        try {
            val group = if (inspect && denseGrid && overviewStep == 1)
                inspectionGroup(key,requireNotNull(detailSource).maximum) else null
            val previous = group?.let { inspected.get(it.key) }
            if (group != null && previous != null) {
                probe?.inspectionHit()
                val painted = vectorWork(dense = true) {
                    probe.measurePreparation {
                        denseVectorImage(ByteArray(0), group.detail, denseStyle(key.level, night),
                            indexed = indexed, inspect = true, retained = previous) { ensureActive() }
                    }
                }
                if (painted != null) return@coroutineScope finish(painted)
            }
            val outcome = when (val result = fetch(layer, key, probe)) {
                is TileReadResult.Available -> validatedBytes(result)?.let { RasterTileBytes.Available(it) }
                    ?: RasterTileBytes.Failed(TileReadFailure.CORRUPT_DATA)
                is TileReadResult.Vector -> when {
                    result.bytes.size > (if (result.dense) DENSE_TILE_BYTES else OfflineVectorStyle.MAX_BYTES) -> RasterTileBytes.Failed(TileReadFailure.RESPONSE_TOO_LARGE)
                    pyramid.tileSize != 512 -> RasterTileBytes.Failed(TileReadFailure.UNSUPPORTED_CONTENT)
                    result.dense -> {
                        val retained = group?.let {
                            inspected.decode(it.key) {
                                vectorWork(dense = true) {
                                    probe.measurePreparation {
                                        decodeVectorFeatures(result.bytes.toByteArray(), inspectionLayers, denseStyle(key.level).lineNames)
                                    }
                                }
                            }
                        }
                        vectorWork(dense = true) {
                            probe.measurePreparation {
                                val bytes = if (retained == null) result.bytes.toByteArray() else ByteArray(0)
                                denseVectorImage(bytes, result.detail, denseStyle(key.level, night), indexed = indexed,
                                    inspect = inspect && group == null, retained = retained, overviewStep = overviewStep) { ensureActive() }
                                    ?: RasterTileBytes.Failed(TileReadFailure.CORRUPT_DATA)
                            }
                        }
                    }
                    else -> vectorWork(dense = false) {
                        probe.measurePreparation { OfflineVectorStyle.mesh(result.bytes.toByteArray()) }?.let { RasterTileBytes.Vector(it) }
                            ?: RasterTileBytes.Failed(TileReadFailure.CORRUPT_DATA)
                    }
                }
                TileReadResult.Missing -> RasterTileBytes.Missing
                is TileReadResult.Failed -> RasterTileBytes.Failed(result.reason)
            }
            finish(outcome)
        } catch (cancelled: CancellationException) {
            probe?.cancelled()
            throw cancelled
        } catch (_: Exception) {
            finish(RasterTileBytes.Failed(TileReadFailure.IO))
        } finally {
            withContext(NonCancellable) {
                lock.withLock { readers.remove(job) }
            }
        }
    }

    private suspend fun validatedBytes(result: TileReadResult.Available): ByteArray? {
        if (result.bytes.size > 2_000_000) return null
        val payload = result.bytes.toByteArray()
        if (!matchesFormat(payload, result.format)) return null
        return payload.takeIf { withContext(Dispatchers.Default) { prepare { validate(payload, pyramid.tileSize) } } }
    }

    private suspend fun complete(layer: String, key: TileKey, outcome: RasterTileBytes): RasterTileBytes = lock.withLock {
        currentCoroutineContext().ensureActive()
        if (closed) return@withLock RasterTileBytes.Failed(TileReadFailure.CLOSED)
        onEvent(when (outcome) {
            is RasterTileBytes.Available, is RasterTileBytes.Vector, is RasterTileBytes.Dense -> MapEvent.TileLoaded(layer, key)
            RasterTileBytes.Missing -> MapEvent.TileMissing(layer, key)
            is RasterTileBytes.Failed -> MapEvent.TileFailed(layer, key, outcome.reason)
        })
        outcome
    }

    suspend fun close() = withContext(NonCancellable) {
        closeLock.withLock {
            val active = lock.withLock { if (closed) return@withContext; closed = true; readers.toList() }
            active.forEach { it.cancel() }
            active.joinAll()
            if (pool.owns(trialOwner)) selectTrial(TileTrial.Standard, 2)
            sources.values.forEach {
                try { it.close() } catch (_: Exception) { onEvent(MapEvent.Unavailable(MapUnavailableReason.SOURCE_CLEANUP)) }
            }
        }
    }

    companion object {
        private val pool = PreparationPool()
        internal val poolLimit get() = pool.effective
        private val denseWorkers = Dispatchers.Default.limitedParallelism(2)

        suspend fun open(pyramid: TilePyramid, layers: List<RasterLayer>, onEvent: (MapEvent) -> Unit,
                         budget: TileWorkBudget? = null,
                         capture: () -> MapPresentationCapture? = { null },
                         validate: (ByteArray, Int) -> Boolean = ::hasExpectedRasterDimensions): RasterTileSession {
            require(layers.map { it.id }.distinct().size == layers.size)
            val sources = linkedMapOf<String, TileSource>()
            try {
                for (layer in layers) sources[layer.id] = layer.source.open()
                currentCoroutineContext().ensureActive()
                return RasterTileSession(pyramid, sources, onEvent, pool.client(), budget?.client(), capture, validate)
            } catch (failure: Throwable) {
                withContext(NonCancellable) { sources.values.forEach { try { it.close() } catch (_: Exception) { } } }
                throw failure
            }
        }
    }
}

internal expect fun hasExpectedRasterDimensions(bytes: ByteArray, tileSize: Int): Boolean

private fun matchesFormat(bytes: ByteArray, format: RasterTileFormat): Boolean = when (format) {
    RasterTileFormat.PNG -> bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
    RasterTileFormat.JPEG -> bytes.size >= 3 && bytes[0] == (-1).toByte() && bytes[1] == (-40).toByte() && bytes[2] == (-1).toByte()
}
