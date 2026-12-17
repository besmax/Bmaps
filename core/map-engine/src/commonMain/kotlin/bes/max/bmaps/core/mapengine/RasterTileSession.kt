/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.Buffer
import kotlinx.io.RawSource

internal class RasterTileSession private constructor(
    private val pyramid: TilePyramid,
    private val sources: Map<String, TileSource>,
    private val onEvent: (MapEvent) -> Unit,
    private val validate: (ByteArray, Int) -> Boolean,
) {
    private val lock = Mutex()
    private val closeLock = Mutex()
    private var closed = false
    private val readers = mutableSetOf<Job>()

    suspend fun stream(layer: String, row: Int, column: Int, level: Int): RawSource? =
        bytes(layer, row.toLong(), column.toLong(), level)?.let { payload -> Buffer().apply { write(payload) } }

    suspend fun bytes(layer: String, row: Long, column: Long, level: Int): ByteArray? = coroutineScope {
        val key = pyramid.sourceKey(level, row, column) ?: return@coroutineScope null
        val job = currentCoroutineContext().job
        if (!lock.withLock { !closed && readers.add(job) }) return@coroutineScope null
        try {
            when (val result = sources.getValue(layer).read(key)) {
                is TileReadResult.Available -> {
                    val payload = validatedBytes(result)
                    if (payload == null) {
                        complete(MapEvent.TileFailed(layer, key, TileReadFailure.CORRUPT_DATA))
                    } else {
                        complete(MapEvent.TileLoaded(layer, key), payload)
                    }
                }
                TileReadResult.Missing -> complete(MapEvent.TileMissing(layer, key))
                is TileReadResult.Failed -> complete(MapEvent.TileFailed(layer, key, result.reason))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            complete(MapEvent.TileFailed(layer, key, TileReadFailure.IO))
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
        return payload.takeIf { withContext(Dispatchers.Default) { validate(payload, pyramid.tileSize) } }
    }

    private suspend fun complete(event: MapEvent, payload: ByteArray? = null): ByteArray? = lock.withLock {
        currentCoroutineContext().ensureActive()
        if (closed) return@withLock null
        onEvent(event)
        payload
    }

    suspend fun close() = withContext(NonCancellable) {
        closeLock.withLock {
            val active = lock.withLock { if (closed) return@withContext; closed = true; readers.toList() }
            active.forEach { it.cancel() }
            active.joinAll()
            sources.values.forEach {
                try { it.close() } catch (_: Exception) { onEvent(MapEvent.Unavailable(MapUnavailableReason.SOURCE_CLEANUP)) }
            }
        }
    }

    companion object {
        suspend fun open(pyramid: TilePyramid, layers: List<RasterLayer>, onEvent: (MapEvent) -> Unit,
                         validate: (ByteArray, Int) -> Boolean = ::hasExpectedRasterDimensions): RasterTileSession {
            require(layers.map { it.id }.distinct().size == layers.size)
            val sources = linkedMapOf<String, TileSource>()
            try {
                for (layer in layers) sources[layer.id] = layer.source.open()
                currentCoroutineContext().ensureActive()
                return RasterTileSession(pyramid, sources, onEvent, validate)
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
