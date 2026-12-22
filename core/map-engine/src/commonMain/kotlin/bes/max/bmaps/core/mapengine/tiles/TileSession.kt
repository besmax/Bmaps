/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.tiles

import bes.max.bmaps.core.mapengine.metrics.TileMetrics
import bes.max.bmaps.core.mapengine.metrics.measurePreparation
import bes.max.bmaps.core.mapengine.metrics.measureRead

import bes.max.bmaps.core.mapengine.MapEvent
import bes.max.bmaps.core.mapengine.MapUnavailableReason
import bes.max.bmaps.core.mapengine.RasterTileFormat
import bes.max.bmaps.core.mapengine.TileKey
import bes.max.bmaps.core.mapengine.TileLayer
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.TileReadFailure
import bes.max.bmaps.core.mapengine.TileReadResult
import bes.max.bmaps.core.mapengine.TileSource
import bes.max.bmaps.core.mapengine.metrics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.vector.DENSE_TILE_BYTES
import bes.max.bmaps.core.mapengine.vector.InspectedSources
import bes.max.bmaps.core.mapengine.vector.VectorPackageV1
import bes.max.bmaps.core.mapengine.vector.OfflineVectorStyle
import bes.max.bmaps.core.mapengine.vector.VectorInspection
import bes.max.bmaps.core.mapengine.vector.denseStyle
import bes.max.bmaps.core.mapengine.vector.denseVectorImage
import bes.max.bmaps.core.mapengine.vector.inspectionGroup
import bes.max.bmaps.core.mapengine.vector.inspectionLayers
import bes.max.mir.decodeVectorFeatures
import bes.max.mir.tiles.TileWorkBudget
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.Buffer
import kotlinx.io.RawSource

internal sealed interface TilePayload {
    class Available(val bytes: ByteArray) : TilePayload
    class Dense(
        val image: MirPixels,
        val names: List<bes.max.mir.VectorName>,
        val inspection: VectorInspection? = null,
    ) : TilePayload
    class Vector(val mesh: bes.max.mir.VectorMesh) : TilePayload
    data object Missing : TilePayload
    data class Failed(val reason: TileReadFailure) : TilePayload
}

internal class TileSession private constructor(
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
        (readBytes(layer, row, column, level) as? TilePayload.Available)?.bytes

    suspend fun readBytes(layer: String, row: Long, column: Long, level: Int, night: Boolean = false, indexed: Boolean = false, inspect: Boolean = false,
                          overviewStep: Int = 1): TilePayload = coroutineScope {
        val key = pyramid.sourceKey(level, row, column)
            ?: return@coroutineScope TilePayload.Failed(TileReadFailure.INVALID_REQUEST)
        val job = currentCoroutineContext().job
        if (!lock.withLock { !closed && readers.add(job) }) {
            return@coroutineScope TilePayload.Failed(TileReadFailure.CLOSED)
        }
        val probe = metrics
        suspend fun finish(outcome: TilePayload) = complete(layer, key, outcome).also {
            when (it) {
                TilePayload.Missing -> probe?.missing()
                is TilePayload.Failed -> probe?.failed()
                else -> probe?.available()
            }
        }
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
                if (painted != null) return@coroutineScope finish(TilePayload.Dense(painted.image, painted.names, painted.inspection))
            }
            val outcome = when (val result = fetch(layer, key, probe)) {
                is TileReadResult.Available -> validatedBytes(result)?.let { TilePayload.Available(it) }
                    ?: TilePayload.Failed(TileReadFailure.CORRUPT_DATA)
                is TileReadResult.Vector -> when {
                    result.bytes.size > (if (result.dense) DENSE_TILE_BYTES else VectorPackageV1.MAX_BYTES) -> TilePayload.Failed(TileReadFailure.RESPONSE_TOO_LARGE)
                    pyramid.tileSize != 512 -> TilePayload.Failed(TileReadFailure.UNSUPPORTED_CONTENT)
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
                                    ?.let { TilePayload.Dense(it.image, it.names, it.inspection) }
                                    ?: TilePayload.Failed(TileReadFailure.CORRUPT_DATA)
                            }
                        }
                    }
                    else -> vectorWork(dense = false) {
                        probe.measurePreparation { OfflineVectorStyle.mesh(result.bytes.toByteArray()) }?.let { TilePayload.Vector(it) }
                            ?: TilePayload.Failed(TileReadFailure.CORRUPT_DATA)
                    }
                }
                TileReadResult.Missing -> TilePayload.Missing
                is TileReadResult.Failed -> TilePayload.Failed(result.reason)
            }
            finish(outcome)
        } catch (cancelled: CancellationException) {
            probe?.cancelled()
            throw cancelled
        } catch (_: Exception) {
            finish(TilePayload.Failed(TileReadFailure.IO))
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

    private suspend fun complete(layer: String, key: TileKey, outcome: TilePayload): TilePayload = lock.withLock {
        currentCoroutineContext().ensureActive()
        if (closed) return@withLock TilePayload.Failed(TileReadFailure.CLOSED)
        onEvent(when (outcome) {
            is TilePayload.Available, is TilePayload.Vector, is TilePayload.Dense -> MapEvent.TileLoaded(layer, key)
            TilePayload.Missing -> MapEvent.TileMissing(layer, key)
            is TilePayload.Failed -> MapEvent.TileFailed(layer, key, outcome.reason)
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

        suspend fun open(pyramid: TilePyramid, layers: List<TileLayer>, onEvent: (MapEvent) -> Unit,
                         budget: TileWorkBudget? = null,
                         capture: () -> MapPresentationCapture? = { null },
                         validate: (ByteArray, Int) -> Boolean = ::hasExpectedRasterDimensions): TileSession {
            require(layers.map { it.id }.distinct().size == layers.size)
            val sources = linkedMapOf<String, TileSource>()
            try {
                for (layer in layers) sources[layer.id] = layer.source.open()
                currentCoroutineContext().ensureActive()
                return TileSession(pyramid, sources, onEvent, pool.client(), budget?.client(), capture, validate)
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
